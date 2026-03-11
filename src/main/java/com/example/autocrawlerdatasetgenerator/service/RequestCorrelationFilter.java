package com.example.autocrawlerdatasetgenerator.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class RequestCorrelationFilter extends OncePerRequestFilter {
    public static final String ATTR_REQUEST_ID = "requestId";
    public static final String ATTR_API_KEY_ID = "apiKeyId";
    private static final Logger log = LoggerFactory.getLogger(RequestCorrelationFilter.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String requestId = resolveRequestId(request.getHeader("X-Request-Id"));
        request.setAttribute(ATTR_REQUEST_ID, requestId);
        response.setHeader("X-Request-Id", requestId);

        long started = System.nanoTime();
        MDC.put("requestId", requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
            String runId = safeToString(request.getAttribute("runId"));
            String apiKeyId = safeToString(request.getAttribute(ATTR_API_KEY_ID));
            if (!runId.isBlank()) {
                MDC.put("runId", runId);
            }
            if (!apiKeyId.isBlank()) {
                MDC.put("apiKeyId", apiKeyId);
            }
            log.info("{}", serializeEvent(request, response, requestId, runId, apiKeyId, elapsedMs));
            MDC.remove("apiKeyId");
            MDC.remove("runId");
            MDC.remove("requestId");
        }
    }

    private static String serializeEvent(
            HttpServletRequest request,
            HttpServletResponse response,
            String requestId,
            String runId,
            String apiKeyId,
            long elapsedMs
    ) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("ts", Instant.now().toString());
        event.put("event", "http_request");
        event.put("requestId", requestId);
        event.put("method", request.getMethod());
        event.put("path", request.getRequestURI());
        event.put("status", response.getStatus());
        event.put("durationMs", Math.max(0L, elapsedMs));
        event.put("remoteIp", resolveClientIp(request));
        if (!runId.isBlank()) {
            event.put("runId", runId);
        }
        if (!apiKeyId.isBlank()) {
            event.put("apiKeyId", apiKeyId);
        }
        try {
            return mapper.writeValueAsString(event);
        } catch (Exception ignored) {
            return "{\"event\":\"http_request\",\"requestId\":\"" + escapeJson(requestId) + "\"}";
        }
    }

    private static String resolveClientIp(HttpServletRequest request) {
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

    private static String resolveRequestId(String provided) {
        if (provided == null || provided.isBlank()) {
            return UUID.randomUUID().toString();
        }
        String trimmed = provided.trim();
        return trimmed.length() <= 128 ? trimmed : trimmed.substring(0, 128);
    }

    private static String safeToString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String escapeJson(String value) {
        return value == null ? "" : value.replace("\"", "");
    }
}
