package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.ApiKeyCreateRequest;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyIssueResult;
import com.example.autocrawlerdatasetgenerator.model.ApiKeySummary;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyUsageSummary;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
public class ApiKeyController {
    private final ApiAccessService apiAccessService;

    public ApiKeyController(ApiAccessService apiAccessService) {
        this.apiAccessService = apiAccessService;
    }

    @PostMapping("/apikeys")
    public ResponseEntity<?> createApiKey(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid ApiKeyCreateRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            ApiKeyIssueResult result = apiAccessService.createKey(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid API key request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Unable to create API key.")));
        }
    }

    @GetMapping("/apikeys")
    public ResponseEntity<?> listApiKeys(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam(value = "owner", required = false) String owner
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        List<ApiKeySummary> keys = apiAccessService.listKeys(owner);
        return ResponseEntity.ok(keys);
    }

    @PostMapping("/apikeys/{keyId}/rotate")
    public ResponseEntity<?> rotateApiKey(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("keyId") String keyId
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        Optional<ApiKeyIssueResult> rotated = apiAccessService.rotateKey(keyId);
        return rotated.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "API key not found.")));
    }

    @PostMapping("/apikeys/{keyId}/revoke")
    public ResponseEntity<?> revokeApiKey(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("keyId") String keyId
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        boolean revoked = apiAccessService.revokeKey(keyId);
        if (!revoked) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "API key not found."));
        }
        return ResponseEntity.ok(Map.of("keyId", keyId, "revoked", "true"));
    }

    @GetMapping("/apikeys/{keyId}/usage")
    public ResponseEntity<?> usage(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("keyId") String keyId,
            @RequestParam(value = "date", required = false) String date
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        LocalDate usageDate;
        try {
            usageDate = (date == null || date.isBlank()) ? LocalDate.now() : LocalDate.parse(date);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid date. Use YYYY-MM-DD."));
        }
        Optional<ApiKeyUsageSummary> usage = apiAccessService.usageForKey(keyId, usageDate);
        return usage.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "API key not found.")));
    }

    private ResponseEntity<Map<String, String>> validateAdmin(String adminToken) {
        if (!apiAccessService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Access control is disabled."));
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
