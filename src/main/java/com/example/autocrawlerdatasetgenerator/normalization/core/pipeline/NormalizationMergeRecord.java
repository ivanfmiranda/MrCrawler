package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

public record NormalizationMergeRecord(
        String entityType,
        String mergedFromEntityId,
        String mergedIntoFingerprint,
        String strategy,
        double similarity,
        String scope
) {
}
