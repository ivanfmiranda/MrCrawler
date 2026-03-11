package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.DedupeCoordinator;
import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.DedupeDecision;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.AttributeMap;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.EntityProvenance;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Relation;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationProfile;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationValidator;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.ValidationOutcome;
import com.example.autocrawlerdatasetgenerator.normalization.core.scoring.ConfidenceScorer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class NormalizationPipeline {
    private static final int SAMPLE_LIMIT = 5;
    private static final Logger log = LoggerFactory.getLogger(NormalizationPipeline.class);

    private static final Comparator<NormalizationInput> INPUT_ORDER = Comparator
            .comparing((NormalizationInput v) -> normalize(v == null ? null : v.runId()))
            .thenComparing(v -> normalize(v == null ? null : v.url()))
            .thenComparing(v -> normalize(v == null ? null : v.chunkId()))
            .thenComparing(v -> normalize(v == null ? null : v.title()))
            .thenComparing(v -> safeText(v).toLowerCase(Locale.ROOT));

    private static final Comparator<Entity> ENTITY_ORDER = Comparator
            .comparing((Entity v) -> normalize(v == null ? null : v.type()))
            .thenComparing(v -> normalize(v == null ? null : v.id()))
            .thenComparing(v -> normalize(v == null ? null : v.provenance().runId()))
            .thenComparing(v -> normalize(v == null ? null : v.provenance().url()))
            .thenComparing(v -> normalize(v == null ? null : v.provenance().chunkId()))
            .thenComparing(v -> normalize(v == null ? null : v.provenance().extractorId()));

    private static final Comparator<Relation> RELATION_ORDER = Comparator
            .comparing((Relation v) -> normalize(v == null ? null : v.type()))
            .thenComparing(v -> normalize(v == null ? null : v.fromEntityId()))
            .thenComparing(v -> normalize(v == null ? null : v.toEntityId()))
            .thenComparing(v -> attributeSummary(v == null ? null : v.attributes()));

    private final ConfidenceScorer confidenceScorer;
    private final NormalizationLlmGuardService llmGuardService;

    public NormalizationPipeline(
            ConfidenceScorer confidenceScorer,
            NormalizationLlmGuardService llmGuardService
    ) {
        this.confidenceScorer = confidenceScorer;
        this.llmGuardService = llmGuardService;
    }

    public NormalizationResult run(
            NormalizationProfile profile,
            List<NormalizationInput> inputs,
            Set<String> enabledExtractors,
            DedupeCoordinator dedupeCoordinator,
            String codeVersion,
            String configFingerprint
    ) {
        Instant startedAt = Instant.now();
        if (profile == null) {
            return emptyResult(
                    "",
                    startedAt,
                    Instant.now(),
                    normalizeScope(dedupeCoordinator),
                    normalize(codeVersion),
                    normalize(configFingerprint),
                    List.of("Profile missing.")
            );
        }

        List<NormalizationExtractor> extractors = profile.extractors() == null ? List.of() : profile.extractors();
        List<NormalizationValidator> validators = sortedValidators(profile.validators());
        Set<String> enabled = normalizeSet(enabledExtractors);
        List<String> availableExtractorIds = extractorIds(extractors);
        Set<String> selectedExtractorIds = selectedExtractorIds(availableExtractorIds, enabled);
        InputNormalizationSummary inputSummary = normalizeInputs(inputs);
        List<NormalizationInput> normalizedInputs = inputSummary.inputs();
        int inputsTotal = safeList(inputs).size();
        Map<String, Long> filterReasonsCount = orderedMap(inputSummary.filterReasonsCount());

        log.info(
                "normalization_pipeline_start profile={} inputsTotal={} inputsAfterFilters={} filterReasonsCount={} availableExtractorsCount={} selectedExtractorsCount={} selectedExtractors={}",
                normalize(profile.id()),
                inputsTotal,
                normalizedInputs.size(),
                filterReasonsCount,
                availableExtractorIds.size(),
                selectedExtractorIds.size(),
                selectedExtractorIds
        );

        List<String> inputNotes = inputDebugNotes(inputsTotal, normalizedInputs.size(), filterReasonsCount);
        if (normalizedInputs.isEmpty()) {
            List<String> notes = new ArrayList<>(inputNotes);
            notes.add("No normalization inputs.");
            return emptyResult(
                    normalize(profile.id()),
                    startedAt,
                    Instant.now(),
                    normalizeScope(dedupeCoordinator),
                    normalize(codeVersion),
                    normalize(configFingerprint),
                    notes
            );
        }

        if (availableExtractorIds.isEmpty()) {
            List<String> notes = new ArrayList<>(inputNotes);
            notes.add("No extractors registered for profile.");
            return emptyResult(
                    normalize(profile.id()),
                    startedAt,
                    Instant.now(),
                    normalizeScope(dedupeCoordinator),
                    normalize(codeVersion),
                    normalize(configFingerprint),
                    notes
            );
        }

        if (!enabled.isEmpty() && selectedExtractorIds.isEmpty()) {
            List<String> notes = new ArrayList<>(inputNotes);
            notes.add("No extractors selected by request/config.");
            notes.add("availableExtractors=" + String.join(",", availableExtractorIds));
            notes.add("requestedExtractors=" + String.join(",", enabled));
            return emptyResult(
                    normalize(profile.id()),
                    startedAt,
                    Instant.now(),
                    normalizeScope(dedupeCoordinator),
                    normalize(codeVersion),
                    normalize(configFingerprint),
                    notes
            );
        }

        LinkedHashSet<String> appliedExtractors = new LinkedHashSet<>();
        List<String> notes = new ArrayList<>(inputNotes);
        List<Entity> rawEntities = new ArrayList<>();
        List<Relation> rawRelations = new ArrayList<>();
        Map<String, Long> extractorEntityCounts = new LinkedHashMap<>();
        Map<String, Long> validationErrors = new LinkedHashMap<>();
        Map<String, String> normalizedIdByRawId = new LinkedHashMap<>();

        for (NormalizationInput input : normalizedInputs) {
            for (NormalizationExtractor extractor : extractors) {
                if (extractor == null) {
                    continue;
                }
                String extractorId = normalize(extractor.id());
                if (!enabled.isEmpty() && !enabled.contains(extractorId)) {
                    continue;
                }
                if (!extractor.supports(input)) {
                    continue;
                }

                ExtractionBatch batch = runExtractor(extractor, extractorId, input, notes);
                if (batch == null) {
                    continue;
                }

                appliedExtractors.add(extractorId);
                for (String note : safeList(batch.notes())) {
                    notes.add(extractorId + ":" + note);
                }

                int entitiesFromExtractor = 0;
                for (Entity entity : safeList(batch.entities())) {
                    if (entity == null) {
                        continue;
                    }
                    String rawId = normalize(entity.id());
                    Entity normalizedEntity = normalizeEntity(entity, input, extractorId);
                    if (!rawId.isBlank()) {
                        normalizedIdByRawId.putIfAbsent(rawId, normalizedEntity.id());
                    }
                    rawEntities.add(normalizedEntity);
                    entitiesFromExtractor++;
                }
                if (entitiesFromExtractor > 0) {
                    extractorEntityCounts.merge(extractorId, (long) entitiesFromExtractor, Long::sum);
                }
                rawRelations.addAll(safeList(batch.relations()));
            }
        }

        if (rawEntities.isEmpty()) {
            if (appliedExtractors.isEmpty()) {
                notes.add("No extractors applied for provided inputs.");
            } else {
                notes.add("Extractors applied but produced zero entities.");
            }
            Instant finishedAt = Instant.now();
            NormalizationRunManifest manifest = new NormalizationRunManifest(
                    normalize(profile.id()),
                    new ArrayList<>(appliedExtractors),
                    normalize(codeVersion),
                    normalize(configFingerprint),
                    normalizeScope(dedupeCoordinator),
                    startedAt.toString(),
                    finishedAt.toString(),
                    0,
                    0,
                    0
            );
            return new NormalizationResult(
                    normalize(profile.id()),
                    new ArrayList<>(appliedExtractors),
                    List.of(),
                    List.of(),
                    List.of(),
                    0,
                    0,
                    0,
                    0d,
                    new LinkedHashMap<>(extractorEntityCounts),
                    manifest,
                    emptyReport(),
                    sortedNotes(notes)
            );
        }

        List<Entity> sortedRawEntities = new ArrayList<>(rawEntities);
        sortedRawEntities.sort(ENTITY_ORDER);

        remapEntityAttributeRefs(sortedRawEntities, normalizedIdByRawId);
        List<Relation> normalizedRelations = normalizeRelations(rawRelations, normalizedIdByRawId);

        int duplicatesSkipped = 0;
        int rejectedByValidators = 0;
        int validationsTotal = 0;
        List<NormalizationMergeRecord> merges = new ArrayList<>();

        Map<String, String> mergedIntoByEntityId = new LinkedHashMap<>();
        Map<String, String> entityIdByFingerprint = new LinkedHashMap<>();
        Map<String, Entity> acceptedById = new LinkedHashMap<>();
        List<Entity> acceptedEntities = new ArrayList<>();

        for (Entity entity : sortedRawEntities) {
            DedupeDecision dedupeDecision = dedupeCoordinator == null
                    ? DedupeDecision.unique(entity.stableKey(), entity.id(), "none", "run")
                    : dedupeCoordinator.evaluateAndRemember(entity);

            if (dedupeDecision.duplicate()) {
                duplicatesSkipped++;
                String mergedInto = firstNonBlank(
                        dedupeDecision.mergedIntoEntityId(),
                        entityIdByFingerprint.get(dedupeDecision.fingerprint()),
                        dedupeDecision.fingerprint()
                );
                mergedIntoByEntityId.put(entity.id(), mergedInto);
                merges.add(new NormalizationMergeRecord(
                        entity.type(),
                        entity.id(),
                        mergedInto,
                        dedupeDecision.strategy(),
                        dedupeDecision.similarity(),
                        dedupeDecision.scope()
                ));
                continue;
            }

            List<ValidationOutcome> outcomes = new ArrayList<>();
            boolean hasError = false;
            for (NormalizationValidator validator : validators) {
                if (validator == null || !validator.supports(entity)) {
                    continue;
                }
                ValidationOutcome outcome = validator.validate(entity, firstInputForEntity(entity, normalizedInputs));
                if (outcome == null) {
                    continue;
                }
                validationsTotal++;
                outcomes.add(outcome);
                if (outcome.reason() != null && !outcome.reason().isBlank() && outcome.decision() != ValidationOutcome.Decision.INFO) {
                    validationErrors.merge(outcome.reason(), 1L, Long::sum);
                }
                if (outcome.decision() == ValidationOutcome.Decision.ERROR) {
                    hasError = true;
                }
            }
            if (hasError) {
                rejectedByValidators++;
                continue;
            }

            double confidence = confidenceScorer == null ? entity.confidence() : confidenceScorer.score(entity, outcomes);
            entity.setConfidence(confidence);
            for (String key : entity.attributes().keys()) {
                if (!entity.attributeConfidence().containsKey(key)) {
                    entity.setAttributeConfidence(key, confidence);
                }
            }
            acceptedById.put(entity.id(), entity);
            acceptedEntities.add(entity);
            mergedIntoByEntityId.put(entity.id(), entity.id());
            if (!dedupeDecision.fingerprint().isBlank()) {
                entityIdByFingerprint.putIfAbsent(dedupeDecision.fingerprint(), entity.id());
            }
        }

        acceptedEntities.sort(ENTITY_ORDER);
        List<Relation> relations = dedupeAndFilterRelations(normalizedRelations, mergedIntoByEntityId, acceptedById);

        double averageConfidence = acceptedEntities.isEmpty()
                ? 0d
                : acceptedEntities.stream().mapToDouble(Entity::confidence).average().orElse(0d);

        Instant finishedAt = Instant.now();
        NormalizationReport report = buildReport(acceptedEntities, validationErrors, duplicatesSkipped, rawEntities.size());
        NormalizationRunManifest manifest = new NormalizationRunManifest(
                normalize(profile.id()),
                new ArrayList<>(appliedExtractors),
                normalize(codeVersion),
                normalize(configFingerprint),
                normalizeScope(dedupeCoordinator),
                startedAt.toString(),
                finishedAt.toString(),
                acceptedEntities.size(),
                relations.size(),
                merges.size()
        );

        return new NormalizationResult(
                normalize(profile.id()),
                new ArrayList<>(appliedExtractors),
                acceptedEntities,
                relations,
                merges,
                duplicatesSkipped,
                rejectedByValidators,
                validationsTotal,
                averageConfidence,
                orderedMap(extractorEntityCounts),
                manifest,
                report,
                sortedNotes(notes)
        );
    }

    private ExtractionBatch runExtractor(
            NormalizationExtractor extractor,
            String extractorId,
            NormalizationInput input,
            List<String> notes
    ) {
        if ("llm_optional".equals(extractorId) && llmGuardService != null) {
            int estimatedCost = Math.max(1, safeText(input).length() / 400);
            NormalizationLlmGuardService.LlmDecision llmDecision = llmGuardService.request(estimatedCost);
            notes.add("llm_optional traceId=" + llmDecision.traceId() + " reason=" + llmDecision.reason());
            if (!llmDecision.allowed()) {
                return ExtractionBatch.empty().addNote("llm_optional skipped");
            }
            try {
                return CompletableFuture.supplyAsync(() -> extractor.extract(input))
                        .get(Math.max(1, llmDecision.timeoutMs()), TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                notes.add("llm_optional traceId=" + llmDecision.traceId() + " reason=llm_timeout_or_error");
                return ExtractionBatch.empty().addNote("llm_optional timeout/error");
            }
        }
        return extractor.extract(input);
    }

    private static NormalizationInput firstInputForEntity(Entity entity, List<NormalizationInput> inputs) {
        if (entity == null || inputs == null || inputs.isEmpty()) {
            return NormalizationInput.of("", "", "text/plain", "", "");
        }
        String url = normalize(entity.provenance().url());
        String chunkId = normalize(entity.provenance().chunkId());
        for (NormalizationInput input : inputs) {
            if (url.equals(normalize(input.url())) && chunkId.equals(normalize(input.chunkId()))) {
                return input;
            }
        }
        return inputs.get(0);
    }

    private static List<Relation> dedupeAndFilterRelations(
            List<Relation> relations,
            Map<String, String> mergedIntoByEntityId,
            Map<String, Entity> acceptedById
    ) {
        Map<String, Relation> unique = new LinkedHashMap<>();
        for (Relation relation : safeList(relations)) {
            if (relation == null) {
                continue;
            }
            String from = resolveFinalId(relation.fromEntityId(), mergedIntoByEntityId);
            String to = resolveFinalId(relation.toEntityId(), mergedIntoByEntityId);
            if (!acceptedById.containsKey(from) || !acceptedById.containsKey(to)) {
                continue;
            }
            Relation remapped = relation.withRemappedIds(from, to);
            unique.putIfAbsent(relationKey(remapped), remapped);
        }
        List<Relation> out = new ArrayList<>(unique.values());
        out.sort(RELATION_ORDER);
        return out;
    }

    private static String resolveFinalId(String entityId, Map<String, String> mergedIntoByEntityId) {
        String current = normalize(entityId);
        if (current.isBlank()) {
            return "";
        }
        String previous = "";
        int hops = 0;
        while (!current.isBlank() && !current.equals(previous) && hops < 10) {
            previous = current;
            current = firstNonBlank(mergedIntoByEntityId.get(current), current);
            hops++;
        }
        return current;
    }

    private static String relationKey(Relation relation) {
        return normalize(relation.type())
                + "|from=" + normalize(relation.fromEntityId())
                + "|to=" + normalize(relation.toEntityId())
                + "|attrs=" + attributeSummary(relation.attributes());
    }

    private static String attributeSummary(AttributeMap attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return "";
        }
        return new TreeMap<>(attributes.asMap()).entrySet().stream()
                .map(v -> normalize(v.getKey()) + "=" + normalize(v.getValue() == null ? "" : v.getValue().toString()))
                .collect(Collectors.joining("|"));
    }

    private static List<Relation> normalizeRelations(List<Relation> rawRelations, Map<String, String> normalizedIdByRawId) {
        List<Relation> out = new ArrayList<>();
        for (Relation relation : safeList(rawRelations)) {
            if (relation == null) {
                continue;
            }
            String from = firstNonBlank(normalizedIdByRawId.get(normalize(relation.fromEntityId())), normalize(relation.fromEntityId()));
            String to = firstNonBlank(normalizedIdByRawId.get(normalize(relation.toEntityId())), normalize(relation.toEntityId()));
            out.add(relation.withRemappedIds(from, to));
        }
        out.sort(RELATION_ORDER);
        return out;
    }

    private static void remapEntityAttributeRefs(List<Entity> entities, Map<String, String> normalizedIdByRawId) {
        if (entities == null || entities.isEmpty() || normalizedIdByRawId.isEmpty()) {
            return;
        }
        for (Entity entity : entities) {
            if (entity == null || entity.attributes() == null || entity.attributes().isEmpty()) {
                continue;
            }
            for (Map.Entry<String, String> entry : normalizedIdByRawId.entrySet()) {
                entity.attributes().replaceStringValue(entry.getKey(), entry.getValue());
            }
        }
    }

    private static Entity normalizeEntity(Entity entity, NormalizationInput input, String extractorId) {
        EntityProvenance source = entity.provenance() == null
                ? EntityProvenance.of("", "", "", "")
                : entity.provenance();
        EntityProvenance provenance = EntityProvenance.of(
                firstNonBlank(source.runId(), input.runId()),
                firstNonBlank(source.url(), input.url()),
                firstNonBlank(source.chunkId(), input.chunkId()),
                firstNonBlank(source.extractorId(), extractorId)
        );
        Entity normalized = new Entity(
                entity.id(),
                entity.type(),
                provenance,
                copyAttributes(entity.attributes()),
                entity.confidence()
        );
        for (Map.Entry<String, Double> entry : entity.attributeConfidence().entrySet()) {
            normalized.setAttributeConfidence(entry.getKey(), entry.getValue() == null ? entity.confidence() : entry.getValue());
        }
        normalized.setId(normalized.stableKey());
        return normalized;
    }

    private static AttributeMap copyAttributes(AttributeMap source) {
        AttributeMap out = AttributeMap.of();
        if (source == null || source.isEmpty()) {
            return out;
        }
        for (Map.Entry<String, Object> entry : source.asMap().entrySet()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static InputNormalizationSummary normalizeInputs(List<NormalizationInput> inputs) {
        List<NormalizationInput> out = new ArrayList<>();
        Map<String, Long> filterReasonsCount = new LinkedHashMap<>();
        for (NormalizationInput input : safeList(inputs)) {
            if (input == null) {
                incrementCounter(filterReasonsCount, "nullInput");
                continue;
            }
            NormalizationInput normalized = new NormalizationInput(
                    normalize(input.runId()),
                    normalize(input.chunkId()),
                    normalize(input.url()),
                    normalize(input.title()),
                    firstNonBlank(normalize(input.contentType()), "text/plain"),
                    input.rawHtml() == null ? "" : input.rawHtml(),
                    input.rawText() == null ? "" : input.rawText()
            );
            if (safeText(normalized).isBlank() && (normalized.rawHtml() == null || normalized.rawHtml().isBlank())) {
                incrementCounter(filterReasonsCount, "emptyContent");
                continue;
            }
            out.add(normalized);
        }
        out.sort(INPUT_ORDER);
        return new InputNormalizationSummary(out, filterReasonsCount);
    }

    private static List<NormalizationValidator> sortedValidators(List<NormalizationValidator> validators) {
        List<NormalizationValidator> out = new ArrayList<>(safeList(validators));
        out.sort(Comparator.comparing(v -> normalize(v == null ? null : v.id())));
        return out;
    }

    private static NormalizationReport buildReport(
            List<Entity> entities,
            Map<String, Long> validationErrors,
            int duplicatesSkipped,
            int rawEntities
    ) {
        Map<String, Long> entityTypes = entities.stream()
                .collect(Collectors.groupingBy(v -> normalize(v.type()), LinkedHashMap::new, Collectors.counting()));
        Map<String, Long> sortedTypes = sortByCountDesc(entityTypes);
        Map<String, Long> sortedErrors = sortByCountDesc(validationErrors);
        double dedupeRate = rawEntities <= 0 ? 0d : duplicatesSkipped / (double) rawEntities;
        Map<String, Long> histogram = buildHistogram(entities);
        List<NormalizationEntitySample> high = sampleEntities(entities, Comparator.comparingDouble(Entity::confidence).reversed());
        List<NormalizationEntitySample> low = sampleEntities(entities, Comparator.comparingDouble(Entity::confidence));
        return new NormalizationReport(sortedTypes, sortedErrors, dedupeRate, histogram, high, low);
    }

    private static Map<String, Long> buildHistogram(List<Entity> entities) {
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        out.put("0.0-0.2", 0L);
        out.put("0.2-0.4", 0L);
        out.put("0.4-0.6", 0L);
        out.put("0.6-0.8", 0L);
        out.put("0.8-1.0", 0L);
        for (Entity entity : safeList(entities)) {
            double value = entity == null ? 0d : entity.confidence();
            String key;
            if (value < 0.2d) {
                key = "0.0-0.2";
            } else if (value < 0.4d) {
                key = "0.2-0.4";
            } else if (value < 0.6d) {
                key = "0.4-0.6";
            } else if (value < 0.8d) {
                key = "0.6-0.8";
            } else {
                key = "0.8-1.0";
            }
            out.merge(key, 1L, Long::sum);
        }
        return out;
    }

    private static List<NormalizationEntitySample> sampleEntities(List<Entity> entities, Comparator<Entity> comparator) {
        List<Entity> sorted = new ArrayList<>(safeList(entities));
        sorted.sort(comparator.thenComparing(v -> normalize(v.id())));
        List<NormalizationEntitySample> out = new ArrayList<>();
        for (Entity entity : sorted) {
            if (entity == null) {
                continue;
            }
            out.add(new NormalizationEntitySample(
                    entity.id(),
                    entity.type(),
                    entity.confidence(),
                    summarizeEntity(entity)
            ));
            if (out.size() >= SAMPLE_LIMIT) {
                break;
            }
        }
        return out;
    }

    private static String summarizeEntity(Entity entity) {
        if (entity == null || entity.attributes() == null || entity.attributes().isEmpty()) {
            return "";
        }
        return new TreeMap<>(entity.attributes().asMap()).entrySet().stream()
                .limit(3)
                .map(v -> v.getKey() + "=" + (v.getValue() == null ? "" : v.getValue().toString()))
                .collect(Collectors.joining(" | "));
    }

    private static Map<String, Long> sortByCountDesc(Map<String, Long> input) {
        List<Map.Entry<String, Long>> entries = new ArrayList<>();
        for (Map.Entry<String, Long> entry : safeMap(input).entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                continue;
            }
            entries.add(Map.entry(entry.getKey(), entry.getValue() == null ? 0L : entry.getValue()));
        }
        entries.sort(
                Comparator.<Map.Entry<String, Long>>comparingLong(v -> -v.getValue())
                        .thenComparing(v -> normalize(v.getKey()))
        );
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        for (Map.Entry<String, Long> entry : entries) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static NormalizationResult emptyResult(
            String profile,
            Instant startedAt,
            Instant finishedAt,
            String dedupeScope,
            String codeVersion,
            String configFingerprint,
            List<String> notes
    ) {
        NormalizationRunManifest manifest = new NormalizationRunManifest(
                normalize(profile),
                List.of(),
                normalize(codeVersion),
                normalize(configFingerprint),
                dedupeScope,
                startedAt.toString(),
                finishedAt.toString(),
                0,
                0,
                0
        );
        return new NormalizationResult(
                normalize(profile),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                0,
                0,
                0d,
                Map.of(),
                manifest,
                emptyReport(),
                sortedNotes(notes)
        );
    }

    private static NormalizationReport emptyReport() {
        return new NormalizationReport(
                Map.of(),
                Map.of(),
                0d,
                Map.of(
                        "0.0-0.2", 0L,
                        "0.2-0.4", 0L,
                        "0.4-0.6", 0L,
                        "0.6-0.8", 0L,
                        "0.8-1.0", 0L
                ),
                List.of(),
                List.of()
        );
    }

    private static String normalizeScope(DedupeCoordinator dedupeCoordinator) {
        if (dedupeCoordinator == null) {
            return "run";
        }
        String scope = normalize(dedupeCoordinator.scope());
        return scope.isBlank() ? "run" : scope;
    }

    private static Map<String, Long> orderedMap(Map<String, Long> input) {
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>(safeMap(input).keySet());
        keys.sort(String::compareTo);
        for (String key : keys) {
            out.put(key, Math.max(0L, safeMap(input).getOrDefault(key, 0L)));
        }
        return out;
    }

    private static List<String> sortedNotes(List<String> input) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String note : safeList(input)) {
            if (note == null) {
                continue;
            }
            String normalized = note.trim();
            if (!normalized.isBlank()) {
                unique.add(normalized);
            }
        }
        List<String> out = new ArrayList<>(unique);
        out.sort(String::compareTo);
        return out;
    }

    private static Set<String> normalizeSet(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String value : values) {
            String normalized = normalize(value);
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private static <K, V> Map<K, V> safeMap(Map<K, V> values) {
        return values == null ? Map.of() : values;
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            String normalized = normalize(value);
            if (!normalized.isBlank()) {
                return normalized;
            }
        }
        return "";
    }

    private static String safeText(NormalizationInput input) {
        return input == null ? "" : input.safeText();
    }

    private static List<String> extractorIds(List<NormalizationExtractor> extractors) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (NormalizationExtractor extractor : safeList(extractors)) {
            if (extractor == null) {
                continue;
            }
            String id = normalize(extractor.id()).toLowerCase(Locale.ROOT);
            if (!id.isBlank()) {
                ids.add(id);
            }
        }
        return new ArrayList<>(ids);
    }

    private static Set<String> selectedExtractorIds(List<String> availableExtractorIds, Set<String> enabledExtractors) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        if (availableExtractorIds == null || availableExtractorIds.isEmpty()) {
            return selected;
        }
        if (enabledExtractors == null || enabledExtractors.isEmpty()) {
            selected.addAll(availableExtractorIds);
            return selected;
        }
        for (String available : availableExtractorIds) {
            if (enabledExtractors.contains(available)) {
                selected.add(available);
            }
        }
        return selected;
    }

    private static List<String> inputDebugNotes(int inputsTotal, int inputsAfterFilters, Map<String, Long> filterReasonsCount) {
        List<String> notes = new ArrayList<>();
        notes.add("inputsTotal=" + Math.max(0, inputsTotal));
        notes.add("inputsAfterFilters=" + Math.max(0, inputsAfterFilters));
        for (Map.Entry<String, Long> entry : orderedMap(filterReasonsCount).entrySet()) {
            notes.add("filtered:" + normalize(entry.getKey()) + "=" + Math.max(0L, entry.getValue() == null ? 0L : entry.getValue()));
        }
        return notes;
    }

    private static void incrementCounter(Map<String, Long> counters, String key) {
        if (counters == null) {
            return;
        }
        String normalized = normalize(key);
        if (normalized.isBlank()) {
            normalized = "unknown";
        }
        counters.merge(normalized, 1L, Long::sum);
    }

    private record InputNormalizationSummary(
            List<NormalizationInput> inputs,
            Map<String, Long> filterReasonsCount
    ) {
    }
}
