package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;
import java.util.Optional;

@Component
public class AccessControlInterceptor implements HandlerInterceptor {
    public static final String ATTR_AUTH_CONTEXT = "api.auth.context";
    public static final String ATTR_MAX_RESULTS_PER_REQUEST = "api.maxResultsPerRequest";
    public static final String ATTR_ENDPOINT_GROUP = "api.endpointGroup";
    public static final String ATTR_CONCURRENCY_KEY = "api.concurrency.key";
    public static final String ATTR_API_KEY_ID = "api.keyId";

    private final ApiAccessService apiAccessService;
    private final ApiRateLimiter apiRateLimiter;
    private final ApiConcurrencyLimiter apiConcurrencyLimiter;
    private final DatasetExportService exportService;
    private final ObjectMapper mapper = new ObjectMapper();
    private final String keyHeaderName;
    private final String keyQueryParam;

    public AccessControlInterceptor(
            ApiAccessService apiAccessService,
            ApiRateLimiter apiRateLimiter,
            ApiConcurrencyLimiter apiConcurrencyLimiter,
            DatasetExportService exportService,
            @Value("${crawler.access-control.key-header:X-API-Key}") String keyHeaderName,
            @Value("${crawler.access-control.key-query-param:apiKey}") String keyQueryParam
    ) {
        this.apiAccessService = apiAccessService;
        this.apiRateLimiter = apiRateLimiter;
        this.apiConcurrencyLimiter = apiConcurrencyLimiter;
        this.exportService = exportService;
        this.keyHeaderName = keyHeaderName == null || keyHeaderName.isBlank() ? "X-API-Key" : keyHeaderName.trim();
        this.keyQueryParam = keyQueryParam == null || keyQueryParam.isBlank() ? "apiKey" : keyQueryParam.trim();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!apiAccessService.isEnabled()) {
            return true;
        }

        String path = safePath(request);
        if (!isProtectedPath(path) || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String apiKey = extractApiKey(request);
        if (apiKey == null || apiKey.isBlank()) {
            return writeError(response, 401, "API_KEY_MISSING", "Missing API key.");
        }

        Optional<ApiAccessService.ApiKeyAuthContext> contextOpt = apiAccessService.authenticate(apiKey);
        if (contextOpt.isEmpty()) {
            return writeError(response, 401, "API_KEY_INVALID", "Invalid or revoked API key.");
        }
        ApiAccessService.ApiKeyAuthContext context = contextOpt.get();

        String clientIp = resolveClientIp(request);
        String limiterKey = context.keyIdText() + "|" + clientIp;
        boolean allowedByRateLimiter = apiRateLimiter.allow(
                limiterKey,
                context.requestsPerMinute(),
                context.burstCapacity()
        );
        if (!allowedByRateLimiter) {
            return writeError(response, 429, "RATE_LIMIT_EXCEEDED", "Rate limit exceeded.");
        }

        ApiAccessService.EndpointGroup group = resolveEndpointGroup(path);
        ApiAccessService.QuotaDecision quotaDecision = apiAccessService.checkQuota(context, group);
        if (!quotaDecision.allowed()) {
            return writeError(
                    response,
                    quotaDecision.statusCode(),
                    quotaDecision.reasonCode(),
                    quotaDecision.message()
            );
        }

        String concurrencyKey = context.keyIdText();
        boolean concurrencyOk = apiConcurrencyLimiter.tryAcquire(concurrencyKey, context.concurrentRequests());
        if (!concurrencyOk) {
            return writeError(response, 429, "CONCURRENCY_LIMIT_EXCEEDED", "Concurrency limit exceeded.");
        }

        request.setAttribute(ATTR_AUTH_CONTEXT, context);
        request.setAttribute(ATTR_MAX_RESULTS_PER_REQUEST, context.maxResultsPerRequest());
        request.setAttribute(ATTR_ENDPOINT_GROUP, group);
        request.setAttribute(ATTR_CONCURRENCY_KEY, concurrencyKey);
        request.setAttribute(ATTR_API_KEY_ID, context.keyIdText());
        request.setAttribute(RequestCorrelationFilter.ATTR_API_KEY_ID, context.keyIdText());
        MDC.put("apiKeyId", context.keyIdText());
        return true;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex
    ) {
        if (!apiAccessService.isEnabled()) {
            return;
        }
        MDC.remove("apiKeyId");
        Object ctxObject = request.getAttribute(ATTR_AUTH_CONTEXT);
        if (!(ctxObject instanceof ApiAccessService.ApiKeyAuthContext context)) {
            return;
        }
        Object concurrencyKey = request.getAttribute(ATTR_CONCURRENCY_KEY);
        if (concurrencyKey instanceof String key && !key.isBlank()) {
            apiConcurrencyLimiter.release(key);
        }

        ApiAccessService.EndpointGroup group = resolveGroupFromAttribute(request.getAttribute(ATTR_ENDPOINT_GROUP));
        String path = safePath(request);
        long bytesOut = resolveBytesOut(path, response, group);
        boolean exportRequested = isVersionExportRequest(path) && response.getStatus() < 400;
        apiAccessService.recordUsage(context, group, bytesOut, exportRequested);
    }

    private boolean isProtectedPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        return path.equals("/datasets")
                || path.startsWith("/datasets/")
                || path.startsWith("/exports/");
    }

    private String extractApiKey(HttpServletRequest request) {
        String headerValue = request.getHeader(keyHeaderName);
        if (headerValue != null && !headerValue.isBlank()) {
            return headerValue.trim();
        }
        String queryValue = request.getParameter(keyQueryParam);
        return queryValue == null ? "" : queryValue.trim();
    }

    private static String safePath(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null ? "" : path;
    }

    private static ApiAccessService.EndpointGroup resolveEndpointGroup(String path) {
        String normalized = path == null ? "" : path.toLowerCase();
        if (normalized.contains("/search")) {
            return ApiAccessService.EndpointGroup.SEARCH;
        }
        if (normalized.endsWith("/export") || normalized.contains("/export?") || normalized.startsWith("/exports/")) {
            return ApiAccessService.EndpointGroup.EXPORT;
        }
        return ApiAccessService.EndpointGroup.DATASET;
    }

    private static ApiAccessService.EndpointGroup resolveGroupFromAttribute(Object value) {
        if (value instanceof ApiAccessService.EndpointGroup group) {
            return group;
        }
        return ApiAccessService.EndpointGroup.DATASET;
    }

    private static boolean isVersionExportRequest(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        return path.contains("/versions/") && path.endsWith("/export");
    }

    private long resolveBytesOut(String path, HttpServletResponse response, ApiAccessService.EndpointGroup group) {
        long headerBytes = parseLongSafe(response.getHeader("Content-Length"));
        if (headerBytes > 0L) {
            return headerBytes;
        }
        if (group != ApiAccessService.EndpointGroup.EXPORT) {
            return 0L;
        }
        if (path == null || !path.startsWith("/exports/") || !path.endsWith("/download")) {
            return 0L;
        }
        String exportId = extractExportId(path);
        if (exportId.isBlank()) {
            return 0L;
        }
        return exportService.getExportJob(exportId)
                .map(DatasetExportJobResult::fileSizeBytes)
                .map(size -> size == null ? 0L : Math.max(0L, size))
                .orElse(0L);
    }

    private static String extractExportId(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String[] parts = path.split("/");
        for (int i = 0; i < parts.length; i++) {
            if ("exports".equals(parts[i]) && i + 1 < parts.length) {
                return parts[i + 1];
            }
        }
        return "";
    }

    private static long parseLongSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private String resolveClientIp(HttpServletRequest request) {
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

    private boolean writeError(HttpServletResponse response, int status, String code, String message) throws Exception {
        if (response.isCommitted()) {
            return false;
        }
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        mapper.writeValue(response.getWriter(), Map.of(
                "error", message,
                "code", code
        ));
        return false;
    }
}
