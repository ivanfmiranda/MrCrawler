package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;
import java.util.Map;

public record SourceOnboardingPreviewResult(
        String host,
        boolean complianceReady,
        boolean safeLimitsReady,
        List<String> issues,
        List<String> recommendations,
        Map<String, Object> suggestedPolicy,
        Map<String, Object> suggestedLimits
) {
}
