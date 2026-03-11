package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationProperties;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationQualityGateReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationRunExecution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class NormalizationRunService {
    private static final Logger log = LoggerFactory.getLogger(NormalizationRunService.class);
    private final com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationEngine normalizationEngine;
    private final NormalizationProperties properties;
    private final NormalizationQualityGateEvaluator qualityGateEvaluator;
    private final NormalizationArtifactStoreService artifactStoreService;
    private final NormalizationRunMetadataService metadataService;

    public NormalizationRunService(
            com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationEngine normalizationEngine,
            NormalizationProperties properties,
            NormalizationQualityGateEvaluator qualityGateEvaluator,
            NormalizationArtifactStoreService artifactStoreService,
            NormalizationRunMetadataService metadataService
    ) {
        this.normalizationEngine = normalizationEngine;
        this.properties = properties;
        this.qualityGateEvaluator = qualityGateEvaluator;
        this.artifactStoreService = artifactStoreService;
        this.metadataService = metadataService;
    }

    public NormalizationRunExecution execute(
            String sourceRunId,
            String profile,
            List<String> extractors,
            List<NormalizationInput> inputs,
            boolean persist
    ) {
        Instant startedAt = Instant.now();
        String normalizationRunId = UUID.randomUUID().toString();
        int inputsTotal = inputs == null ? 0 : inputs.size();

        log.info(
                "normalization_run_start normalizationRunId={} sourceRunId={} profile={} extractors={} inputsTotal={} persistRequested={}",
                normalizationRunId,
                safe(sourceRunId),
                safe(profile),
                extractors == null ? List.of() : extractors,
                inputsTotal,
                persist
        );

        NormalizationResult result = normalizationEngine.normalize(profile, extractors, inputs);
        NormalizationQualityGateReport qualityGate = qualityGateEvaluator.evaluate(result);
        String status = qualityGate.passed() ? "PUBLISHED" : "REJECTED";

        Map<String, Object> gateMetrics = qualityGate.metrics() == null ? Map.of() : qualityGate.metrics();
        Map<String, Object> inputDiagnostics = extractInputDiagnostics(result);
        log.info(
                "normalization_run_result normalizationRunId={} sourceRunId={} status={} entities={} relations={} merges={} extractorsApplied={} extractorEntityCounts={} gatePassed={} gateReasons={} gateScore={} gateMetrics={} inputDiagnostics={}",
                normalizationRunId,
                safe(sourceRunId),
                status,
                result == null || result.entities() == null ? 0 : result.entities().size(),
                result == null || result.relations() == null ? 0 : result.relations().size(),
                result == null || result.merges() == null ? 0 : result.merges().size(),
                result == null ? List.of() : result.extractorsApplied(),
                result == null ? Map.of() : result.extractorEntityCounts(),
                qualityGate.passed(),
                qualityGate.failedReasons(),
                qualityGate.qualityScore(),
                gateMetrics,
                inputDiagnostics
        );

        boolean persistenceRequested = persist && properties.isPersistRuns();
        boolean persisted = false;
        String persistenceMode = "none";
        String artifactPath = "";
        String artifactSha = "";

        if (persistenceRequested) {
            NormalizationArtifactStoreService.StoredArtifact artifact = artifactStoreService.store(normalizationRunId, result);
            artifactPath = artifact.path();
            artifactSha = artifact.sha256();
            boolean metadataPersisted = metadataService.persist(
                    normalizationRunId,
                    sourceRunId,
                    result.profile(),
                    result.extractorsApplied(),
                    status,
                    inputs == null ? 0 : inputs.size(),
                    inputs == null ? 0 : inputs.size(),
                    artifactPath,
                    artifactSha,
                    result,
                    qualityGate,
                    startedAt,
                    Instant.now()
            );
            persisted = metadataPersisted;
            if (metadataPersisted && artifact.present()) {
                persistenceMode = "artifact+metadata";
            } else if (metadataPersisted) {
                persistenceMode = "metadata-only";
            } else if (artifact.present()) {
                persistenceMode = "artifact-only";
            }
        }

        return new NormalizationRunExecution(
                normalizationRunId,
                sourceRunId == null ? "" : sourceRunId.trim(),
                status,
                persisted,
                persistenceMode,
                artifactPath,
                artifactSha,
                qualityGate,
                result
        );
    }

    private static Map<String, Object> extractInputDiagnostics(NormalizationResult result) {
        if (result == null || result.notes() == null || result.notes().isEmpty()) {
            return Map.of();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        for (String note : result.notes()) {
            String normalized = safe(note);
            if (normalized.startsWith("inputsTotal=")) {
                out.put("inputsTotal", parseLong(normalized.substring("inputsTotal=".length())));
            } else if (normalized.startsWith("inputsAfterFilters=")) {
                out.put("inputsAfterFilters", parseLong(normalized.substring("inputsAfterFilters=".length())));
            } else if (normalized.startsWith("filtered:")) {
                int idx = normalized.indexOf('=');
                if (idx > "filtered:".length()) {
                    String reason = normalized.substring("filtered:".length(), idx);
                    long count = parseLong(normalized.substring(idx + 1));
                    Map<String, Long> reasons = castReasonMap(out.computeIfAbsent("filterReasonsCount", key -> new LinkedHashMap<String, Long>()));
                    reasons.put(reason, count);
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> castReasonMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Long>) map;
        }
        return new LinkedHashMap<>();
    }

    private static long parseLong(String raw) {
        try {
            return Long.parseLong(safe(raw));
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
