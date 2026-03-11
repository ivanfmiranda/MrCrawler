package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.ApiKeyCreateRequest;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyIssueResult;
import com.example.autocrawlerdatasetgenerator.model.ApiKeySummary;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetChunkSearchHit;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetPageSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import com.example.autocrawlerdatasetgenerator.model.PortalCreateKeyRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalExportRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalMagicLinkConsumeRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalMagicLinkRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalMagicLinkResponse;
import com.example.autocrawlerdatasetgenerator.model.PortalSessionResponse;
import com.example.autocrawlerdatasetgenerator.model.PortalUsageSummary;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.AdminOpsService;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.DatasetExportService;
import com.example.autocrawlerdatasetgenerator.service.PortalAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/portal")
public class PortalController {
    private final PortalAuthService portalAuthService;
    private final ApiAccessService apiAccessService;
    private final CrawlMetadataService metadataService;
    private final DatasetExportService exportService;
    private final AdminOpsService adminOpsService;

    public PortalController(
            PortalAuthService portalAuthService,
            ApiAccessService apiAccessService,
            CrawlMetadataService metadataService,
            DatasetExportService exportService,
            AdminOpsService adminOpsService
    ) {
        this.portalAuthService = portalAuthService;
        this.apiAccessService = apiAccessService;
        this.metadataService = metadataService;
        this.exportService = exportService;
        this.adminOpsService = adminOpsService;
    }

    @PostMapping("/auth/request-link")
    public ResponseEntity<?> requestMagicLink(
            HttpServletRequest servletRequest,
            @RequestBody @Valid PortalMagicLinkRequest request
    ) {
        ResponseEntity<Map<String, String>> serviceUnavailable = validatePortalEnabled();
        if (serviceUnavailable != null) {
            return serviceUnavailable;
        }
        try {
            PortalMagicLinkResponse response = portalAuthService.requestMagicLink(
                    request.getEmail(),
                    resolveClientIp(servletRequest),
                    resolveUserAgent(servletRequest)
            );
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
        } catch (PortalAuthService.PortalRateLimitException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("error", safeError(e, "Too many attempts.")));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid email.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Portal is unavailable.")));
        }
    }

    @PostMapping("/auth/consume")
    public ResponseEntity<?> consumeMagicLink(
            HttpServletRequest servletRequest,
            @RequestBody @Valid PortalMagicLinkConsumeRequest consumeRequest
    ) {
        ResponseEntity<Map<String, String>> serviceUnavailable = validatePortalEnabled();
        if (serviceUnavailable != null) {
            return serviceUnavailable;
        }
        try {
            Optional<PortalAuthService.PortalSessionIssued> issued = portalAuthService.consumeMagicLinkWithSession(
                    consumeRequest.getToken(),
                    resolveClientIp(servletRequest),
                    resolveUserAgent(servletRequest)
            );
            if (issued.isEmpty()) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("error", "Invalid or expired magic link."));
            }

            PortalAuthService.PortalSessionIssued sessionIssued = issued.get();
            ResponseCookie cookie = buildSessionCookie(servletRequest, sessionIssued.sessionId(), portalAuthService.sessionTtl());
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, cookie.toString())
                    .body(sessionIssued.session());
        } catch (PortalAuthService.PortalRateLimitException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("error", safeError(e, "Too many attempts.")));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId
    ) {
        ResponseEntity<Map<String, String>> serviceUnavailable = validatePortalEnabled();
        if (serviceUnavailable != null) {
            return serviceUnavailable;
        }
        Optional<PortalSessionResponse> session = portalAuthService.sessionFromCookieWithCsrfRefresh(
                sessionId,
                resolveClientIp(request),
                resolveUserAgent(request)
        );
        if (session.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated."));
        }
        return ResponseEntity.ok(session.get());
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<?> logout(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestHeader(value = PortalAuthService.PORTAL_CSRF_HEADER, required = false) String csrfToken
    ) {
        ResponseEntity<Map<String, String>> serviceUnavailable = validatePortalEnabled();
        if (serviceUnavailable != null) {
            return serviceUnavailable;
        }
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        ResponseEntity<Map<String, String>> csrfFailure = validateCsrf(sessionId, csrfToken);
        if (csrfFailure != null) {
            return csrfFailure;
        }
        portalAuthService.logout(sessionId);
        ResponseCookie clearCookie = buildSessionCookie(request, "", Duration.ZERO);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clearCookie.toString())
                .body(Map.of("ok", true));
    }

    @GetMapping("/plans")
    public ResponseEntity<?> plans(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        List<BillingPlanSummary> plans = apiAccessService.listPlans();
        return ResponseEntity.ok(plans);
    }

    @GetMapping("/keys")
    public ResponseEntity<?> keys(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        List<ApiKeySummary> keys = apiAccessService.listKeys(session.get().owner());
        return ResponseEntity.ok(keys);
    }

    @PostMapping("/keys")
    public ResponseEntity<?> createKey(
            HttpServletRequest servletRequest,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestHeader(value = PortalAuthService.PORTAL_CSRF_HEADER, required = false) String csrfToken,
            @RequestBody @Valid PortalCreateKeyRequest body
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, servletRequest);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        ResponseEntity<Map<String, String>> csrfFailure = validateCsrf(sessionId, csrfToken);
        if (csrfFailure != null) {
            return csrfFailure;
        }
        String owner = session.get().owner();
        ApiKeyCreateRequest createRequest = toCreateRequest(owner, body);
        try {
            ApiKeyIssueResult result = apiAccessService.createKey(createRequest);
            return ResponseEntity.status(HttpStatus.CREATED).body(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid API key request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "API key service unavailable.")));
        }
    }

    @PostMapping("/keys/{keyId}/rotate")
    public ResponseEntity<?> rotateKey(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestHeader(value = PortalAuthService.PORTAL_CSRF_HEADER, required = false) String csrfToken,
            @PathVariable("keyId") String keyId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        ResponseEntity<Map<String, String>> csrfFailure = validateCsrf(sessionId, csrfToken);
        if (csrfFailure != null) {
            return csrfFailure;
        }
        String owner = session.get().owner();
        Optional<ApiKeySummary> key = apiAccessService.keyByIdForOwner(owner, keyId);
        if (key.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "API key not found."));
        }
        Optional<ApiKeyIssueResult> rotated = apiAccessService.rotateKey(keyId);
        return rotated.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "API key not found.")));
    }

    @PostMapping("/keys/{keyId}/revoke")
    public ResponseEntity<?> revokeKey(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestHeader(value = PortalAuthService.PORTAL_CSRF_HEADER, required = false) String csrfToken,
            @PathVariable("keyId") String keyId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        ResponseEntity<Map<String, String>> csrfFailure = validateCsrf(sessionId, csrfToken);
        if (csrfFailure != null) {
            return csrfFailure;
        }
        String owner = session.get().owner();
        Optional<ApiKeySummary> key = apiAccessService.keyByIdForOwner(owner, keyId);
        if (key.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "API key not found."));
        }
        boolean revoked = apiAccessService.revokeKey(keyId);
        if (!revoked) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "API key not found."));
        }
        return ResponseEntity.ok(Map.of("keyId", keyId, "revoked", true));
    }

    @GetMapping("/usage/today")
    public ResponseEntity<?> usageToday(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        PortalUsageSummary usage = apiAccessService.usageForOwnerToday(session.get().owner());
        return ResponseEntity.ok(usage);
    }

    @GetMapping("/datasets")
    public ResponseEntity<?> datasets(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }
        String owner = session.get().owner();
        return ResponseEntity.ok(filterVisibleDatasets(owner, metadataService.listDatasets()));
    }

    @GetMapping("/datasets/{name}/versions")
    public ResponseEntity<?> datasetVersions(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @PathVariable("name") String datasetName
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }
        String owner = session.get().owner();
        if (!isDatasetVisible(owner, datasetName)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Dataset not found."));
        }
        List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(datasetName);
        return ResponseEntity.ok(versions);
    }

    @GetMapping("/datasets/{name}/versions/{version}/search")
    public ResponseEntity<?> datasetSearch(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @PathVariable("name") String datasetName,
            @PathVariable("version") int version,
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "limit", defaultValue = "20") int limit,
            @RequestParam(value = "offset", defaultValue = "0") int offset
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }
        String owner = session.get().owner();
        if (!isDatasetVisible(owner, datasetName)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Dataset not found."));
        }
        int boundedLimit = Math.min(200, Math.max(1, limit));
        int boundedOffset = Math.max(0, offset);
        List<DatasetChunkSearchHit> hits = metadataService.searchDatasetChunks(datasetName, version, query, boundedLimit, boundedOffset);
        return ResponseEntity.ok(hits);
    }

    @GetMapping("/datasets/{name}/versions/{version}/pages")
    public ResponseEntity<?> datasetPages(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @PathVariable("name") String datasetName,
            @PathVariable("version") int version,
            @RequestParam(value = "urlContains", defaultValue = "") String urlContains,
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "limit", defaultValue = "20") int limit,
            @RequestParam(value = "offset", defaultValue = "0") int offset
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }
        String owner = session.get().owner();
        if (!isDatasetVisible(owner, datasetName)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Dataset not found."));
        }
        int boundedLimit = Math.min(200, Math.max(1, limit));
        int boundedOffset = Math.max(0, offset);
        List<DatasetPageSummary> pages = metadataService.listDatasetPages(datasetName, version, urlContains, query, boundedLimit, boundedOffset);
        return ResponseEntity.ok(pages);
    }

    @PostMapping("/exports")
    public ResponseEntity<?> requestExport(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestHeader(value = PortalAuthService.PORTAL_CSRF_HEADER, required = false) String csrfToken,
            @RequestBody @Valid PortalExportRequest body
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        ResponseEntity<Map<String, String>> csrfFailure = validateCsrf(sessionId, csrfToken);
        if (csrfFailure != null) {
            return csrfFailure;
        }
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }

        String owner = session.get().owner();
        if (!isDatasetVisible(owner, body.getDatasetName())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Dataset not found."));
        }

        Optional<ApiAccessService.ApiKeyAuthContext> context = apiAccessService.contextForOwnerKeyId(owner, body.getKeyId());
        if (context.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "API key not found."));
        }

        ApiAccessService.QuotaDecision quotaDecision = apiAccessService.checkQuota(context.get(), ApiAccessService.EndpointGroup.EXPORT);
        if (!quotaDecision.allowed()) {
            return ResponseEntity.status(quotaDecision.statusCode())
                    .body(Map.of("error", quotaDecision.message(), "code", quotaDecision.reasonCode()));
        }

        DatasetExportFormat format;
        try {
            format = DatasetExportFormat.fromString(body.getFormat());
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid export format.")));
        }

        try {
            DatasetExportJobResult result = exportService.requestExport(
                    body.getDatasetName(),
                    body.getDatasetVersion(),
                    format,
                    body.isForce()
            );
            apiAccessService.recordUsage(context.get(), ApiAccessService.EndpointGroup.EXPORT, 0L, true);
            HttpStatus status = "COMPLETED".equalsIgnoreCase(result.status()) ? HttpStatus.OK : HttpStatus.ACCEPTED;
            return ResponseEntity.status(status).body(result);
        } catch (IllegalArgumentException e) {
            String error = safeError(e, "Invalid export request.");
            if (error.toLowerCase(Locale.ROOT).contains("not found")) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", error));
            }
            return ResponseEntity.badRequest().body(Map.of("error", error));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Export service unavailable.")));
        }
    }

    @GetMapping("/exports")
    public ResponseEntity<?> listExports(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestParam(value = "limit", defaultValue = "50") int limit
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }

        int boundedLimit = Math.min(200, Math.max(1, limit));
        String owner = session.get().owner();
        Set<String> visibleDatasets = visibleDatasetNames(owner);
        if (visibleDatasets.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }

        List<DatasetExportJobResult> jobs = exportService.listExportJobs(Math.min(1000, boundedLimit * 10));
        List<DatasetExportJobResult> filtered = new ArrayList<>();
        for (DatasetExportJobResult job : jobs) {
            if (job != null && visibleDatasets.contains(job.datasetName())) {
                filtered.add(job);
                if (filtered.size() >= boundedLimit) {
                    break;
                }
            }
        }
        return ResponseEntity.ok(filtered);
    }

    @GetMapping("/exports/{exportId}")
    public ResponseEntity<?> exportStatus(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @PathVariable("exportId") String exportId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }

        String owner = session.get().owner();
        Optional<DatasetExportJobResult> job = exportService.getExportJob(exportId);
        if (job.isEmpty() || !isDatasetVisible(owner, job.get().datasetName())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Export job not found."));
        }
        return ResponseEntity.ok(job.get());
    }

    @GetMapping("/admin/summary")
    public ResponseEntity<?> adminSummary(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        AdminScope scope = adminScope(session.get());
        if (!scope.allowed()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required."));
        }
        return ResponseEntity.ok(adminOpsService.summary(scope.tenantId(), scope.allowedOwners()));
    }

    @GetMapping("/admin/runs")
    public ResponseEntity<?> adminRuns(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestParam(value = "dataset", required = false) String dataset,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        AdminScope scope = adminScope(session.get());
        if (!scope.allowed()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required."));
        }
        return ResponseEntity.ok(adminOpsService.listRuns(dataset, status, limit, scope.allowedOwners()));
    }

    @GetMapping("/admin/datasets/status")
    public ResponseEntity<?> adminDatasetStatus(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        AdminScope scope = adminScope(session.get());
        if (!scope.allowed()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required."));
        }
        return ResponseEntity.ok(adminOpsService.listDatasetStatus(limit, scope.allowedOwners()));
    }

    @GetMapping("/admin/queue/dead-letter")
    public ResponseEntity<?> adminDeadLetter(
            HttpServletRequest request,
            @CookieValue(value = PortalAuthService.PORTAL_SESSION_COOKIE, required = false) String sessionId,
            @RequestParam(value = "jobType", required = false) String jobType,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        Optional<PortalSessionResponse> session = requireSession(sessionId, request);
        if (session.isEmpty()) {
            return unauthorizedPortal();
        }
        AdminScope scope = adminScope(session.get());
        if (!scope.allowed()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Admin role required."));
        }
        return ResponseEntity.ok(adminOpsService.deadLetterJobs(scope.tenantId(), jobType, limit));
    }

    private Optional<PortalSessionResponse> requireSession(String sessionId, HttpServletRequest request) {
        ResponseEntity<Map<String, String>> serviceUnavailable = validatePortalEnabled();
        if (serviceUnavailable != null) {
            return Optional.empty();
        }
        return portalAuthService.sessionFromCookie(
                sessionId,
                resolveClientIp(request),
                resolveUserAgent(request)
        );
    }

    private ResponseEntity<Map<String, String>> validateCsrf(String sessionId, String csrfToken) {
        if (sessionId == null || sessionId.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated."));
        }
        if (!portalAuthService.validateCsrf(sessionId, csrfToken)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Invalid CSRF token."));
        }
        return null;
    }

    private ResponseEntity<Map<String, String>> unauthorizedPortal() {
        if (!portalAuthService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "Portal is disabled."));
        }
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated."));
    }

    private ResponseEntity<Map<String, String>> validatePortalEnabled() {
        if (!portalAuthService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "error", "Portal is disabled."
            ));
        }
        return null;
    }

    private static String safeError(Exception e, String fallback) {
        if (e == null || e.getMessage() == null || e.getMessage().isBlank()) {
            return fallback;
        }
        return e.getMessage();
    }

    private ApiKeyCreateRequest toCreateRequest(String owner, PortalCreateKeyRequest request) {
        ApiKeyCreateRequest create = new ApiKeyCreateRequest();
        create.setOwner(owner);
        create.setName(request.getName());

        Optional<BillingCustomerSummary> customer = apiAccessService.customerByOwner(owner);
        customer.ifPresent(summary -> {
            create.setCustomerId(summary.customerId());
            if (request.getPlan() == null || request.getPlan().isBlank()) {
                create.setPlan(summary.planId());
            }
        });

        if (create.getPlan() == null || create.getPlan().isBlank()) {
            create.setPlan(request.getPlan());
        }
        create.setDailyRequestQuota(request.getDailyRequestQuota());
        create.setDailySearchQuota(request.getDailySearchQuota());
        create.setDailyExportQuota(request.getDailyExportQuota());
        create.setBytesOutPerDay(request.getBytesOutPerDay());
        create.setConcurrentRequests(request.getConcurrentRequests());
        create.setRequestsPerMinute(request.getRequestsPerMinute());
        create.setBurstCapacity(request.getBurstCapacity());
        create.setMaxResultsPerRequest(request.getMaxResultsPerRequest());
        create.setExportAllowed(request.getExportAllowed());
        return create;
    }

    private boolean isDatasetVisible(String owner, String datasetName) {
        if (datasetName == null || datasetName.isBlank()) {
            return false;
        }
        List<DatasetSummary> datasets = metadataService.listDatasets();
        for (DatasetSummary dataset : datasets) {
            if (dataset != null && dataset.datasetName().equalsIgnoreCase(datasetName)) {
                return isVisibleToOwner(owner, dataset);
            }
        }
        return false;
    }

    private List<DatasetSummary> filterVisibleDatasets(String owner, List<DatasetSummary> datasets) {
        List<DatasetSummary> filtered = new ArrayList<>();
        if (datasets == null || datasets.isEmpty()) {
            return filtered;
        }
        for (DatasetSummary dataset : datasets) {
            if (dataset != null && isVisibleToOwner(owner, dataset)) {
                filtered.add(dataset);
            }
        }
        return filtered;
    }

    private Set<String> visibleDatasetNames(String owner) {
        Set<String> names = new HashSet<>();
        for (DatasetSummary dataset : filterVisibleDatasets(owner, metadataService.listDatasets())) {
            names.add(dataset.datasetName());
        }
        return names;
    }

    private static boolean isVisibleToOwner(String owner, DatasetSummary dataset) {
        if (dataset == null) {
            return false;
        }
        String normalizedOwner = owner == null ? "" : owner.trim().toLowerCase(Locale.ROOT);
        String datasetOwner = dataset.owner() == null ? "" : dataset.owner().trim().toLowerCase(Locale.ROOT);
        if (!normalizedOwner.isBlank() && normalizedOwner.equals(datasetOwner)) {
            return true;
        }
        String visibility = dataset.visibility() == null ? "" : dataset.visibility().trim().toLowerCase(Locale.ROOT);
        if (visibility.isBlank()) {
            return true;
        }
        return "public".equals(visibility) || "unlisted".equals(visibility);
    }

    private AdminScope adminScope(PortalSessionResponse session) {
        if (session == null || session.owner() == null || session.owner().isBlank()) {
            return AdminScope.denied();
        }
        String role = session.role() == null ? "" : session.role().trim().toLowerCase(Locale.ROOT);
        if ("global_admin".equals(role) || session.globalAdmin()) {
            return AdminScope.global();
        }
        if ("tenant_admin".equals(role)) {
            String tenantId = session.tenantId();
            if (tenantId == null || tenantId.isBlank()) {
                return AdminScope.denied();
            }
            Set<String> owners = apiAccessService.ownersForTenant(tenantId, 5000);
            if (owners.isEmpty()) {
                owners = Set.of(session.owner().trim().toLowerCase(Locale.ROOT));
            }
            return new AdminScope(true, tenantId, owners);
        }
        return AdminScope.denied();
    }

    private static ResponseCookie buildSessionCookie(HttpServletRequest request, String value, Duration ttl) {
        long seconds = ttl == null ? -1L : ttl.getSeconds();
        if (seconds < 0L) {
            seconds = -1L;
        }
        boolean secure = isSecureRequest(request);
        return ResponseCookie.from(PortalAuthService.PORTAL_SESSION_COOKIE, value == null ? "" : value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path("/")
                .maxAge(seconds)
                .build();
    }

    private static String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            String[] parts = forwardedFor.split(",");
            if (parts.length > 0 && !parts[0].isBlank()) {
                return parts[0].trim();
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }

    private static String resolveUserAgent(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        String userAgent = request.getHeader("User-Agent");
        return userAgent == null ? "" : userAgent.trim();
    }

    private static boolean isSecureRequest(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        if (request.isSecure()) {
            return true;
        }
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        return forwardedProto != null && forwardedProto.equalsIgnoreCase("https");
    }

    private record AdminScope(boolean allowed, String tenantId, Set<String> allowedOwners) {
        static AdminScope denied() {
            return new AdminScope(false, null, Set.of());
        }

        static AdminScope global() {
            return new AdminScope(true, null, Set.of());
        }
    }
}
