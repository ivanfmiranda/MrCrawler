package com.autocrawler.catalogconsumer.service;

import com.autocrawler.catalogconsumer.domain.entity.MergeDecisionEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartCodeEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartDimensionEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartEntity;
import com.autocrawler.catalogconsumer.domain.entity.SourceEvidenceEntity;
import com.autocrawler.catalogconsumer.domain.entity.VehicleCompatibilityEntity;
import com.autocrawler.catalogconsumer.domain.enums.CodeType;
import com.autocrawler.catalogconsumer.domain.enums.MergeDecisionType;
import com.autocrawler.catalogconsumer.ingest.CodeSignal;
import com.autocrawler.catalogconsumer.ingest.DiscoverRecord;
import com.autocrawler.catalogconsumer.merge.MergeCandidateRecord;
import com.autocrawler.catalogconsumer.repository.MergeDecisionRepository;
import com.autocrawler.catalogconsumer.repository.PartCodeRepository;
import com.autocrawler.catalogconsumer.repository.PartDimensionRepository;
import com.autocrawler.catalogconsumer.repository.PartRepository;
import com.autocrawler.catalogconsumer.repository.SourceEvidenceRepository;
import com.autocrawler.catalogconsumer.repository.VehicleCompatibilityRepository;
import com.autocrawler.catalogconsumer.service.model.CatalogBuildResult;
import com.autocrawler.catalogconsumer.util.CodeUtils;
import com.autocrawler.catalogconsumer.util.StableHash;
import com.autocrawler.catalogconsumer.util.TextNormalizer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class CatalogBuilderService {
    private static final Pattern YEAR_PATTERN = Pattern.compile("(?:19|20)\\d{2}");

    private final PartRepository partRepository;
    private final PartCodeRepository partCodeRepository;
    private final PartDimensionRepository partDimensionRepository;
    private final VehicleCompatibilityRepository vehicleCompatibilityRepository;
    private final SourceEvidenceRepository sourceEvidenceRepository;
    private final MergeDecisionRepository mergeDecisionRepository;
    private final Clock clock;

    public CatalogBuilderService(
            PartRepository partRepository,
            PartCodeRepository partCodeRepository,
            PartDimensionRepository partDimensionRepository,
            VehicleCompatibilityRepository vehicleCompatibilityRepository,
            SourceEvidenceRepository sourceEvidenceRepository,
            MergeDecisionRepository mergeDecisionRepository,
            Clock clock
    ) {
        this.partRepository = partRepository;
        this.partCodeRepository = partCodeRepository;
        this.partDimensionRepository = partDimensionRepository;
        this.vehicleCompatibilityRepository = vehicleCompatibilityRepository;
        this.sourceEvidenceRepository = sourceEvidenceRepository;
        this.mergeDecisionRepository = mergeDecisionRepository;
        this.clock = clock;
    }

    @Transactional
    public CatalogBuildResult build(UUID importRunId, Map<String, List<MergeCandidateRecord>> groupedRecords) {
        mergeDecisionRepository.deleteByImportRunId(importRunId);
        sourceEvidenceRepository.deleteByImportRunId(importRunId);

        Instant now = Instant.now(clock);
        List<String> partIds = new ArrayList<>();
        List<MergeDecisionEntity> decisions = new ArrayList<>();
        List<SourceEvidenceEntity> evidences = new ArrayList<>();

        TreeMap<String, List<MergeCandidateRecord>> sorted = new TreeMap<>(groupedRecords);
        for (Map.Entry<String, List<MergeCandidateRecord>> entry : sorted.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            buildOnePart(importRunId, entry.getKey(), entry.getValue(), now, partIds, decisions, evidences);
        }

        if (!decisions.isEmpty()) {
            mergeDecisionRepository.saveAll(decisions);
        }
        if (!evidences.isEmpty()) {
            sourceEvidenceRepository.saveAll(evidences);
        }
        return new CatalogBuildResult(partIds, partIds.size(), decisions.size(), evidences.size());
    }

    private void buildOnePart(
            UUID importRunId,
            String mergeKey,
            List<MergeCandidateRecord> records,
            Instant now,
            List<String> partIds,
            List<MergeDecisionEntity> decisions,
            List<SourceEvidenceEntity> evidences
    ) {
        String partId = StableHash.prefixedId("part", mergeKey, 48);
        Optional<PartEntity> existing = partRepository.findById(partId);

        PartEntity part = existing.orElseGet(PartEntity::new);
        part.setId(partId);
        part.setCanonicalName(pickCanonicalName(records));
        part.setBrand(blankToNull(pickBrand(records)));
        part.setModel(blankToNull(pickModel(records)));
        part.setCategory(blankToNull(pickCategory(records)));
        part.setGlobalConfidence(calculateGlobalConfidence(records));
        part.setReadyMl(false);
        part.setSourceCount(records.size());
        part.setLastImportRunId(importRunId);
        if (part.getCreatedAt() == null) {
            part.setCreatedAt(now);
        }
        part.setUpdatedAt(now);
        partRepository.save(part);

        replaceCodes(partId, records, now);
        replaceDimension(partId, records, now);
        replaceCompatibilities(partId, records, now);

        List<MergeCandidateRecord> ordered = new ArrayList<>(records);
        ordered.sort(Comparator.comparing(this::recordIdentity));
        for (int i = 0; i < ordered.size(); i++) {
            MergeCandidateRecord item = ordered.get(i);
            DiscoverRecord record = item.record();

            MergeDecisionEntity decision = new MergeDecisionEntity();
            decision.setImportRunId(importRunId);
            decision.setSourceRecordId(resolveSourceRecordId(record));
            decision.setMergeKey(mergeKey);
            decision.setPartId(partId);
            decision.setDecisionType((i == 0 && existing.isEmpty()) ? MergeDecisionType.NEW_PART : MergeDecisionType.MERGED);
            decision.setReason(item.mergeReason());
            decision.setConfidence(recordConfidence(record));
            decision.setCreatedAt(now);
            decisions.add(decision);

            addEvidence(evidences, importRunId, partId, record, now);
        }

        partIds.add(partId);
    }

    private void replaceCodes(String partId, List<MergeCandidateRecord> records, Instant now) {
        partCodeRepository.deleteByPartId(partId);
        Map<String, PartCodeEntity> dedupe = new LinkedHashMap<>();

        for (MergeCandidateRecord item : records) {
            DiscoverRecord record = item.record();
            String fallbackBrand = pickBrand(record);

            for (CodeSignal signal : record.getCodes()) {
                CodeType type = CodeUtils.mapType(signal.getType());
                String raw = TextNormalizer.compact(signal.getValue());
                String normalized = CodeUtils.normalizeCodeValue(type, raw);
                if (normalized.isBlank()) {
                    continue;
                }
                String brand = TextNormalizer.compact(signal.getBrand());
                if (brand.isBlank()) {
                    brand = fallbackBrand;
                }
                String key = type.name() + "|" + normalized + "|" + TextNormalizer.normalizeToken(brand);
                if (!dedupe.containsKey(key)) {
                    PartCodeEntity code = new PartCodeEntity();
                    code.setId(StableHash.prefixedId("pc", partId + "|" + key, 44));
                    code.setPartId(partId);
                    code.setType(type);
                    code.setRawValue(limit(raw, 255));
                    code.setNormalizedValue(limit(normalized, 255));
                    code.setBrand(blankToNull(limit(brand, 255)));
                    code.setConfidence(signal.getConfidence() == null ? recordConfidence(record) : clamp(signal.getConfidence()));
                    code.setProvenance(blankToNull(limit(TextNormalizer.compact(signal.getProvenance()), 512)));
                    code.setSourceCount(1);
                    code.setCreatedAt(now);
                    dedupe.put(key, code);
                }
            }

            for (String partNumber : record.getPartNumbersDetected()) {
                String raw = TextNormalizer.compact(partNumber);
                String normalized = CodeUtils.normalizeCodeValue(CodeType.MPN, raw);
                if (normalized.isBlank()) {
                    continue;
                }
                String key = CodeType.MPN.name() + "|" + normalized + "|" + TextNormalizer.normalizeToken(fallbackBrand);
                if (!dedupe.containsKey(key)) {
                    PartCodeEntity code = new PartCodeEntity();
                    code.setId(StableHash.prefixedId("pc", partId + "|" + key, 44));
                    code.setPartId(partId);
                    code.setType(CodeType.MPN);
                    code.setRawValue(limit(raw, 255));
                    code.setNormalizedValue(limit(normalized, 255));
                    code.setBrand(blankToNull(limit(fallbackBrand, 255)));
                    code.setConfidence(recordConfidence(record));
                    code.setProvenance("signals.partNumbersDetected");
                    code.setSourceCount(1);
                    code.setCreatedAt(now);
                    dedupe.put(key, code);
                }
            }
        }

        if (!dedupe.isEmpty()) {
            partCodeRepository.saveAll(dedupe.values());
        }
    }

    private void replaceDimension(String partId, List<MergeCandidateRecord> records, Instant now) {
        partDimensionRepository.deleteByPartId(partId);
        records.stream()
                .map(MergeCandidateRecord::record)
                .filter(record -> record.getDimensions() != null)
                .sorted((a, b) -> {
                    int completeCmp = Boolean.compare(b.getDimensions().isComplete(), a.getDimensions().isComplete());
                    if (completeCmp != 0) {
                        return completeCmp;
                    }
                    return Double.compare(
                            confidenceOr(recordConfidence(b), b.getDimensions().getConfidence()),
                            confidenceOr(recordConfidence(a), a.getDimensions().getConfidence())
                    );
                })
                .findFirst()
                .ifPresent(record -> {
                    PartDimensionEntity dimension = new PartDimensionEntity();
                    dimension.setPartId(partId);
                    dimension.setLengthMm(record.getDimensions().getLengthMm());
                    dimension.setWidthMm(record.getDimensions().getWidthMm());
                    dimension.setHeightMm(record.getDimensions().getHeightMm());
                    dimension.setWeightG(record.getDimensions().getWeightG());
                    dimension.setSource(blankToNull(limit(TextNormalizer.compact(record.getDimensions().getSource()), 255)));
                    dimension.setConfidence(confidenceOr(recordConfidence(record), record.getDimensions().getConfidence()));
                    dimension.setCreatedAt(now);
                    dimension.setUpdatedAt(now);
                    partDimensionRepository.save(dimension);
                });
    }

    private void replaceCompatibilities(String partId, List<MergeCandidateRecord> records, Instant now) {
        vehicleCompatibilityRepository.deleteByPartId(partId);
        Map<String, VehicleCompatibilityEntity> dedupe = new LinkedHashMap<>();
        for (MergeCandidateRecord item : records) {
            DiscoverRecord record = item.record();
            Integer[] years = yearRange(record.getYearsDetected());
            for (String make : record.getVehicleBrands()) {
                String makeValue = TextNormalizer.compact(make).toUpperCase(Locale.ROOT);
                if (makeValue.isBlank()) {
                    continue;
                }
                if (record.getModelsDetected().isEmpty()) {
                    upsertCompatibility(partId, now, dedupe, makeValue, "", years[0], years[1], recordConfidence(record));
                } else {
                    for (String model : record.getModelsDetected()) {
                        upsertCompatibility(partId, now, dedupe, makeValue, TextNormalizer.compact(model), years[0], years[1], recordConfidence(record));
                    }
                }
            }
        }
        if (!dedupe.isEmpty()) {
            vehicleCompatibilityRepository.saveAll(dedupe.values());
        }
    }

    private void upsertCompatibility(
            String partId,
            Instant now,
            Map<String, VehicleCompatibilityEntity> dedupe,
            String make,
            String model,
            Integer yearStart,
            Integer yearEnd,
            double confidence
    ) {
        String key = make + "|" + model.toUpperCase(Locale.ROOT) + "|" + yearStart + "|" + yearEnd;
        if (dedupe.containsKey(key)) {
            return;
        }
        VehicleCompatibilityEntity entity = new VehicleCompatibilityEntity();
        entity.setId(StableHash.prefixedId("vc", partId + "|" + key, 44));
        entity.setPartId(partId);
        entity.setMake(make);
        entity.setModel(blankToNull(model));
        entity.setYearStart(yearStart);
        entity.setYearEnd(yearEnd);
        entity.setEngine(null);
        entity.setConfidence(confidence);
        entity.setCreatedAt(now);
        dedupe.put(key, entity);
    }

    private void addEvidence(
            List<SourceEvidenceEntity> sink,
            UUID importRunId,
            String partId,
            DiscoverRecord record,
            Instant now
    ) {
        addEvidenceValue(sink, importRunId, partId, resolveSourceRecordId(record), "title", record.getTitle(), record, now);
        addEvidenceValue(sink, importRunId, partId, resolveSourceRecordId(record), "url", record.getUrl(), record, now);
        addEvidenceValue(sink, importRunId, partId, resolveSourceRecordId(record), "contentType", record.getContentType(), record, now);
        if (!record.getVehicleBrands().isEmpty()) {
            addEvidenceValue(sink, importRunId, partId, resolveSourceRecordId(record), "vehicleBrand", record.getVehicleBrands().get(0), record, now);
        }
        if (!record.getPartKeywords().isEmpty()) {
            addEvidenceValue(sink, importRunId, partId, resolveSourceRecordId(record), "partKeyword", record.getPartKeywords().get(0), record, now);
        }
    }

    private void addEvidenceValue(
            List<SourceEvidenceEntity> sink,
            UUID importRunId,
            String partId,
            String sourceRecordId,
            String attributeName,
            String attributeValue,
            DiscoverRecord record,
            Instant now
    ) {
        String value = TextNormalizer.compact(attributeValue);
        if (value.isBlank()) {
            return;
        }
        SourceEvidenceEntity entity = new SourceEvidenceEntity();
        entity.setPartId(partId);
        entity.setImportRunId(importRunId);
        entity.setSourceRecordId(sourceRecordId);
        entity.setAttributeName(attributeName);
        entity.setAttributeValue(limit(value, 2000));
        entity.setSourceUrl(blankToNull(limit(TextNormalizer.compact(record.getUrl()), 1024)));
        entity.setProvenance("discover");
        entity.setConfidence(recordConfidence(record));
        entity.setCreatedAt(now);
        sink.add(entity);
    }

    private String pickCanonicalName(List<MergeCandidateRecord> records) {
        return records.stream()
                .map(MergeCandidateRecord::record)
                .sorted((a, b) -> {
                    int quality = Double.compare(recordConfidence(b), recordConfidence(a));
                    if (quality != 0) {
                        return quality;
                    }
                    return Integer.compare(TextNormalizer.compact(b.getTitle()).length(), TextNormalizer.compact(a.getTitle()).length());
                })
                .map(record -> {
                    String title = TextNormalizer.compact(record.getTitle());
                    if (!title.isBlank()) {
                        return title;
                    }
                    return TextNormalizer.compact(record.getChunk());
                })
                .filter(value -> !value.isBlank())
                .findFirst()
                .map(value -> limit(value, 2000))
                .orElse("Unknown Part");
    }

    private String pickBrand(List<MergeCandidateRecord> records) {
        Map<String, Integer> counts = new HashMap<>();
        Map<String, String> original = new HashMap<>();
        for (MergeCandidateRecord item : records) {
            String value = pickBrand(item.record());
            if (value.isBlank()) {
                continue;
            }
            String key = value.toUpperCase(Locale.ROOT);
            counts.put(key, counts.getOrDefault(key, 0) + 1);
            original.putIfAbsent(key, value);
        }
        return counts.entrySet().stream()
                .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(entry -> original.get(entry.getKey()))
                .orElse("");
    }

    private String pickBrand(DiscoverRecord record) {
        if (!record.getVehicleBrands().isEmpty()) {
            return TextNormalizer.compact(record.getVehicleBrands().get(0));
        }
        if (!record.getBrandMentions().isEmpty()) {
            return TextNormalizer.compact(record.getBrandMentions().get(0));
        }
        return "";
    }

    private String pickModel(List<MergeCandidateRecord> records) {
        for (MergeCandidateRecord item : records) {
            if (!item.record().getModelsDetected().isEmpty()) {
                return TextNormalizer.compact(item.record().getModelsDetected().get(0));
            }
        }
        return "";
    }

    private String pickCategory(List<MergeCandidateRecord> records) {
        for (MergeCandidateRecord item : records) {
            if (!item.record().getPartKeywords().isEmpty()) {
                return TextNormalizer.compact(item.record().getPartKeywords().get(0));
            }
        }
        for (MergeCandidateRecord item : records) {
            String contentType = TextNormalizer.compact(item.record().getContentType());
            if (!contentType.isBlank()) {
                return contentType.toLowerCase(Locale.ROOT);
            }
        }
        return "uncategorized";
    }

    private double calculateGlobalConfidence(List<MergeCandidateRecord> records) {
        double sum = 0.0;
        int count = 0;
        boolean hasUsefulCode = false;
        boolean hasCompleteDim = false;
        for (MergeCandidateRecord item : records) {
            DiscoverRecord record = item.record();
            sum += recordConfidence(record);
            count++;
            if (record.getDimensions() != null && record.getDimensions().isComplete()) {
                hasCompleteDim = true;
            }
            for (CodeSignal signal : record.getCodes()) {
                CodeType type = CodeUtils.mapType(signal.getType());
                String normalized = CodeUtils.normalizeCodeValue(type, signal.getValue());
                if (CodeUtils.isUseful(type, normalized, signal.getBrand())) {
                    hasUsefulCode = true;
                    break;
                }
            }
        }
        double avg = count == 0 ? 0.0 : sum / count;
        double sourceBonus = Math.min(0.15, records.size() * 0.03);
        double value = (avg * 0.65) + (hasUsefulCode ? 0.15 : 0.0) + (hasCompleteDim ? 0.10 : 0.0) + sourceBonus;
        return clamp(value);
    }

    private String recordIdentity(MergeCandidateRecord item) {
        DiscoverRecord record = item.record();
        return resolveSourceRecordId(record) + "|" + TextNormalizer.compact(record.getUrl()) + "|" + TextNormalizer.compact(record.getTitle());
    }

    private String resolveSourceRecordId(DiscoverRecord record) {
        String sourceRecordId = TextNormalizer.compact(record.getSourceRecordId());
        if (!sourceRecordId.isBlank()) {
            return sourceRecordId;
        }
        String synthetic = TextNormalizer.compact(record.getUrl()) + "|" + TextNormalizer.compact(record.getTitle()) + "|" + TextNormalizer.compact(record.getChunk());
        return StableHash.prefixedId("src", synthetic, 24);
    }

    private Integer[] yearRange(List<String> yearsDetected) {
        Integer min = null;
        Integer max = null;
        for (String yearText : yearsDetected) {
            Matcher matcher = YEAR_PATTERN.matcher(TextNormalizer.safe(yearText));
            while (matcher.find()) {
                int value = Integer.parseInt(matcher.group());
                if (value < 1900 || value > 2099) {
                    continue;
                }
                if (min == null || value < min) {
                    min = value;
                }
                if (max == null || value > max) {
                    max = value;
                }
            }
        }
        return new Integer[]{min, max};
    }

    private double confidenceOr(double fallback, Double value) {
        if (value == null) {
            return fallback;
        }
        return clamp(value);
    }

    private double recordConfidence(DiscoverRecord record) {
        if (record.getQualityScore() == null) {
            return 0.35;
        }
        return clamp(record.getQualityScore());
    }

    private static double clamp(double value) {
        if (value < 0.0) {
            return 0.0;
        }
        if (value > 1.0) {
            return 1.0;
        }
        return value;
    }

    private static String limit(String value, int maxLength) {
        String safe = TextNormalizer.safe(value);
        if (safe.length() <= maxLength) {
            return safe;
        }
        return safe.substring(0, maxLength);
    }

    private static String blankToNull(String value) {
        String compact = TextNormalizer.compact(value);
        return compact.isBlank() ? null : compact;
    }
}
