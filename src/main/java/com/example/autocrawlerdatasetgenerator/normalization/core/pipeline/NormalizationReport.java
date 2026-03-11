package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import java.util.List;
import java.util.Map;

public record NormalizationReport(
        Map<String, Long> topEntityTypes,
        Map<String, Long> topValidationErrors,
        double dedupeRate,
        Map<String, Long> confidenceHistogram,
        List<NormalizationEntitySample> highConfidenceSamples,
        List<NormalizationEntitySample> lowConfidenceSamples
) {
}
