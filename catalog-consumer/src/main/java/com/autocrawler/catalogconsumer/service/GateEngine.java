package com.autocrawler.catalogconsumer.service;

import com.autocrawler.catalogconsumer.domain.entity.GateResultEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartCodeEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartDimensionEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartEntity;
import com.autocrawler.catalogconsumer.domain.enums.CodeType;
import com.autocrawler.catalogconsumer.domain.enums.GateTarget;
import com.autocrawler.catalogconsumer.repository.GateResultRepository;
import com.autocrawler.catalogconsumer.repository.PartCodeRepository;
import com.autocrawler.catalogconsumer.repository.PartDimensionRepository;
import com.autocrawler.catalogconsumer.repository.PartRepository;
import com.autocrawler.catalogconsumer.service.model.GateEvaluationResult;
import com.autocrawler.catalogconsumer.util.CodeUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class GateEngine {
    private final PartRepository partRepository;
    private final PartCodeRepository partCodeRepository;
    private final PartDimensionRepository partDimensionRepository;
    private final GateResultRepository gateResultRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public GateEngine(
            PartRepository partRepository,
            PartCodeRepository partCodeRepository,
            PartDimensionRepository partDimensionRepository,
            GateResultRepository gateResultRepository,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.partRepository = partRepository;
        this.partCodeRepository = partCodeRepository;
        this.partDimensionRepository = partDimensionRepository;
        this.gateResultRepository = gateResultRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public GateEvaluationResult evaluate(UUID importRunId, GateTarget target, List<PartEntity> parts) {
        List<String> partIds = parts.stream().map(PartEntity::getId).toList();
        Map<String, PartDimensionEntity> dimensionByPart = new LinkedHashMap<>();
        for (PartDimensionEntity dimension : partDimensionRepository.findByPartIdIn(partIds)) {
            dimensionByPart.put(dimension.getPartId(), dimension);
        }

        Map<String, List<PartCodeEntity>> codesByPart = new LinkedHashMap<>();
        for (PartCodeEntity code : partCodeRepository.findByPartIdIn(partIds)) {
            codesByPart.computeIfAbsent(code.getPartId(), ignored -> new ArrayList<>()).add(code);
        }

        long total = parts.size();
        long passed = 0;
        long failed = 0;
        long completeDims = 0;
        long usefulCodes = 0;
        Map<String, Long> reasons = new LinkedHashMap<>();
        Map<String, List<String>> samples = new LinkedHashMap<>();
        List<String> passedPartIds = new ArrayList<>();

        for (PartEntity part : parts) {
            PartDimensionEntity dim = dimensionByPart.get(part.getId());
            boolean hasCompleteDimensions = dim != null && dim.isComplete();
            if (hasCompleteDimensions) {
                completeDims++;
            }

            boolean hasUsefulCode = false;
            for (PartCodeEntity code : codesByPart.getOrDefault(part.getId(), List.of())) {
                if (CodeUtils.isUseful(code.getType(), code.getNormalizedValue(), code.getBrand())) {
                    hasUsefulCode = true;
                    break;
                }
            }
            if (hasUsefulCode) {
                usefulCodes++;
            }

            boolean hasCrossEvidence = part.getSourceCount() >= 2 && part.getGlobalConfidence() >= 0.85;
            boolean passes = (hasCompleteDimensions && hasUsefulCode) || hasCrossEvidence;

            if (passes) {
                passed++;
                passedPartIds.add(part.getId());
            } else {
                failed++;
                if (!hasCompleteDimensions) {
                    addReason(reasons, samples, "dimension_missing", part);
                }
                if (!hasUsefulCode) {
                    addReason(reasons, samples, "no_useful_code", part);
                }
                if (!hasCrossEvidence) {
                    addReason(reasons, samples, "insufficient_cross_evidence", part);
                }
            }
            part.setReadyMl(passes);
        }
        partRepository.saveAll(parts);

        double completeDimensionsRate = rate(completeDims, total);
        double usefulCodeRate = rate(usefulCodes, total);
        double productReadyRate = rate(passed, total);

        GateResultEntity gateResult = gateResultRepository.findByImportRunIdAndTarget(importRunId, target)
                .orElseGet(GateResultEntity::new);
        gateResult.setImportRunId(importRunId);
        gateResult.setTarget(target);
        gateResult.setTotalParts(total);
        gateResult.setPassedParts(passed);
        gateResult.setFailedParts(failed);
        gateResult.setCompleteDimensionsRate(completeDimensionsRate);
        gateResult.setUsefulCodeRate(usefulCodeRate);
        gateResult.setProductReadyRate(productReadyRate);
        gateResult.setTopReasonsJson(toJson(reasons));
        gateResult.setSamplesJson(toJson(samples));
        gateResult.setCreatedAt(Instant.now(clock));
        gateResultRepository.save(gateResult);

        return new GateEvaluationResult(
                target,
                total,
                passed,
                failed,
                completeDimensionsRate,
                usefulCodeRate,
                productReadyRate,
                reasons,
                samples,
                passedPartIds
        );
    }

    public GateTarget parseTarget(String rawValue) {
        String raw = rawValue == null ? "" : rawValue.trim().toLowerCase();
        if (raw.isBlank() || raw.equals("marketplace-ml") || raw.equals("marketplace_ml")) {
            return GateTarget.MARKETPLACE_ML;
        }
        return GateTarget.MARKETPLACE_ML;
    }

    private void addReason(Map<String, Long> reasons, Map<String, List<String>> samples, String reason, PartEntity part) {
        reasons.put(reason, reasons.getOrDefault(reason, 0L) + 1L);
        List<String> list = samples.computeIfAbsent(reason, ignored -> new ArrayList<>());
        if (list.size() < 10) {
            list.add(part.getId() + " | " + part.getCanonicalName());
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private double rate(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return (double) numerator / (double) denominator;
    }
}
