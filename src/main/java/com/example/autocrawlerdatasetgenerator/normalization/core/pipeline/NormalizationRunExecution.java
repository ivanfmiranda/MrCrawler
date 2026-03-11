package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

public record NormalizationRunExecution(
        String normalizationRunId,
        String sourceRunId,
        String status,
        boolean persisted,
        String persistenceMode,
        String artifactPath,
        String artifactSha256,
        NormalizationQualityGateReport qualityGate,
        NormalizationResult result
) {
}
