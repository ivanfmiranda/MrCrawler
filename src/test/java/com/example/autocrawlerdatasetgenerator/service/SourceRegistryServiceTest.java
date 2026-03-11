package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewRequest;
import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceRegistryServiceTest {

    @Test
    void previewShouldFlagMissingComplianceFieldsWhenAllowCrawl() {
        SourceRegistryService service = new SourceRegistryService(
                true,
                true,
                false,
                "",
                "",
                "",
                false,
                true,
                true,
                false,
                800,
                700,
                1,
                true,
                6000
        );

        SourceOnboardingPreviewRequest request = new SourceOnboardingPreviewRequest();
        request.setHost("example.com");
        request.setAllowCrawl(true);
        request.setRequireRobots(true);

        SourceOnboardingPreviewResult preview = service.previewOnboarding(request);
        assertFalse(preview.complianceReady());
        assertTrue(preview.issues().stream().anyMatch(v -> v.contains("sourceAttribution")));
    }

    @Test
    void previewShouldBeReadyWhenComplianceAndLimitsAreSafe() {
        SourceRegistryService service = new SourceRegistryService(
                true,
                true,
                false,
                "",
                "",
                "",
                false,
                true,
                true,
                false,
                800,
                700,
                1,
                true,
                6000
        );

        SourceOnboardingPreviewRequest request = new SourceOnboardingPreviewRequest();
        request.setHost("example.com");
        request.setAllowCrawl(true);
        request.setRequireRobots(true);
        request.setSourceAttribution("example.com");
        request.setLegalBasis("contract");
        request.setTosUrl("https://example.com/tos");
        request.setRequestedDelayMs(900);
        request.setRequestedMaxPagesPerHost(400);
        request.setRequestedMaxRunningPerTenant(1);

        SourceOnboardingPreviewResult preview = service.previewOnboarding(request);
        assertTrue(preview.complianceReady());
        assertTrue(preview.safeLimitsReady());
    }
}
