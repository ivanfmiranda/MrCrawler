package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

public record NormalizationEntitySample(
        String id,
        String type,
        double confidence,
        String summary
) {
}
