package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.SourcePolicySummary;
import com.example.autocrawlerdatasetgenerator.model.SourcePolicyUpsertRequest;
import com.example.autocrawlerdatasetgenerator.model.SourceComplianceSnapshot;
import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewRequest;
import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewResult;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.SourceRegistryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class SourcePolicyController {
    private final SourceRegistryService sourceRegistryService;
    private final ApiAccessService apiAccessService;

    public SourcePolicyController(SourceRegistryService sourceRegistryService, ApiAccessService apiAccessService) {
        this.sourceRegistryService = sourceRegistryService;
        this.apiAccessService = apiAccessService;
    }

    @GetMapping("/compliance/sources")
    public ResponseEntity<?> listPolicies(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        List<SourcePolicySummary> out = sourceRegistryService.listPolicies();
        return ResponseEntity.ok(out);
    }

    @GetMapping("/compliance/sources/{host}")
    public ResponseEntity<?> policyByHost(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("host") String host
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return sourceRegistryService.policyByHost(host)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Source policy not found.")));
    }

    @PostMapping("/compliance/sources")
    public ResponseEntity<?> upsertPolicy(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid SourcePolicyUpsertRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            SourcePolicySummary summary = sourceRegistryService.upsertPolicy(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(summary);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid source policy request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Source registry unavailable.")));
        }
    }

    @PostMapping("/compliance/onboarding/preview")
    public ResponseEntity<?> previewOnboarding(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid SourceOnboardingPreviewRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            SourceOnboardingPreviewResult result = sourceRegistryService.previewOnboarding(request);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid onboarding preview request.")));
        }
    }

    @GetMapping("/compliance/runs/{runId}/snapshots")
    public ResponseEntity<?> runSnapshots(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("runId") String runId,
            @org.springframework.web.bind.annotation.RequestParam(value = "limit", defaultValue = "200") int limit
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        List<SourceComplianceSnapshot> snapshots = sourceRegistryService.listRunSnapshots(runId, limit);
        return ResponseEntity.ok(snapshots);
    }

    private ResponseEntity<Map<String, String>> validateAdmin(String adminToken) {
        if (!sourceRegistryService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Source registry is disabled."));
        }
        if (!apiAccessService.hasAdminTokenConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Admin token is not configured."));
        }
        if (!apiAccessService.isAdminTokenValid(adminToken)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid admin token."));
        }
        return null;
    }

    private static String safeError(Exception e, String fallback) {
        if (e == null || e.getMessage() == null || e.getMessage().isBlank()) {
            return fallback;
        }
        return e.getMessage();
    }
}
