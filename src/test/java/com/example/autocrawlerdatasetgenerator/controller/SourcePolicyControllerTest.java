package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.SourcePolicySummary;
import com.example.autocrawlerdatasetgenerator.model.SourcePolicyUpsertRequest;
import com.example.autocrawlerdatasetgenerator.model.SourceComplianceSnapshot;
import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewRequest;
import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewResult;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.SourceRegistryService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Optional;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SourcePolicyControllerTest {

    @Test
    void upsertShouldReturnCreatedWhenAdminTokenIsValid() {
        SourceRegistryService registryService = mock(SourceRegistryService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(registryService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(registryService.upsertPolicy(org.mockito.ArgumentMatchers.any(SourcePolicyUpsertRequest.class)))
                .thenReturn(new SourcePolicySummary(
                        "example.com",
                        "https://example.com/terms",
                        "example.com",
                        "https://example.com/tos",
                        true,
                        true,
                        "contract",
                        "NONE",
                        null,
                        null,
                        "ok",
                        "2026-02-24T00:00:00Z"
                ));

        SourcePolicyController controller = new SourcePolicyController(registryService, accessService);
        SourcePolicyUpsertRequest request = new SourcePolicyUpsertRequest();
        request.setHost("example.com");
        request.setAllowCrawl(true);

        ResponseEntity<?> response = controller.upsertPolicy("secret", request);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
    }

    @Test
    void listShouldReturnUnauthorizedWhenAdminTokenIsInvalid() {
        SourceRegistryService registryService = mock(SourceRegistryService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(registryService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("bad")).thenReturn(false);

        SourcePolicyController controller = new SourcePolicyController(registryService, accessService);
        ResponseEntity<?> response = controller.listPolicies("bad");
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void byHostShouldReturnNotFoundWhenMissing() {
        SourceRegistryService registryService = mock(SourceRegistryService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(registryService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(registryService.policyByHost("missing.com")).thenReturn(Optional.empty());

        SourcePolicyController controller = new SourcePolicyController(registryService, accessService);
        ResponseEntity<?> response = controller.policyByHost("secret", "missing.com");
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void previewShouldReturnOkWhenAdminTokenIsValid() {
        SourceRegistryService registryService = mock(SourceRegistryService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(registryService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(registryService.previewOnboarding(org.mockito.ArgumentMatchers.any(SourceOnboardingPreviewRequest.class)))
                .thenReturn(new SourceOnboardingPreviewResult(
                        "example.com",
                        true,
                        true,
                        java.util.List.of(),
                        java.util.List.of("ok"),
                        java.util.Map.of("allowCrawl", true),
                        java.util.Map.of("maxPagesPerHost", 800)
                ));

        SourcePolicyController controller = new SourcePolicyController(registryService, accessService);
        SourceOnboardingPreviewRequest request = new SourceOnboardingPreviewRequest();
        request.setHost("example.com");

        ResponseEntity<?> response = controller.previewOnboarding("secret", request);
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void runSnapshotsShouldReturnOkWhenAdminTokenIsValid() {
        SourceRegistryService registryService = mock(SourceRegistryService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(registryService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(registryService.listRunSnapshots("11111111-1111-1111-1111-111111111111", 100))
                .thenReturn(List.of(
                        new SourceComplianceSnapshot(
                                1L,
                                "11111111-1111-1111-1111-111111111111",
                                "example.com",
                                "POLICY",
                                null,
                                "{}",
                                null,
                                null,
                                null,
                                "2026-02-24T00:00:00Z"
                        )
                ));

        SourcePolicyController controller = new SourcePolicyController(registryService, accessService);
        ResponseEntity<?> response = controller.runSnapshots("secret", "11111111-1111-1111-1111-111111111111", 100);
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }
}
