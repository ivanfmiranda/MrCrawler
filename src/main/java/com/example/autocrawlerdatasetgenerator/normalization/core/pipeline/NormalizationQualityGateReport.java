package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import java.util.List;
import java.util.Map;

public record NormalizationQualityGateReport(
        boolean enabled,
        boolean passed,
        double qualityScore,
        List<String> failedReasons,
        Map<String, Object> metrics
) {
}
