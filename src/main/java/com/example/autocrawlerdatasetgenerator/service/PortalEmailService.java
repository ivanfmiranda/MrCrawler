package com.example.autocrawlerdatasetgenerator.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class PortalEmailService {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final boolean enabled;
    private final String provider;
    private final String fromEmail;
    private final String subject;
    private final String resendApiBaseUrl;
    private final String resendApiKey;
    private final String sendgridApiBaseUrl;
    private final String sendgridApiKey;

    public PortalEmailService(
            @Value("${crawler.portal.email.enabled:false}") boolean enabled,
            @Value("${crawler.portal.email.provider:resend}") String provider,
            @Value("${crawler.portal.email.from:noreply@example.com}") String fromEmail,
            @Value("${crawler.portal.email.subject:Your magic link}") String subject,
            @Value("${crawler.portal.email.resend.api-base-url:https://api.resend.com}") String resendApiBaseUrl,
            @Value("${crawler.portal.email.resend.api-key:}") String resendApiKey,
            @Value("${crawler.portal.email.sendgrid.api-base-url:https://api.sendgrid.com}") String sendgridApiBaseUrl,
            @Value("${crawler.portal.email.sendgrid.api-key:}") String sendgridApiKey
    ) {
        this.enabled = enabled;
        this.provider = provider == null || provider.isBlank()
                ? "resend"
                : provider.trim().toLowerCase(Locale.ROOT);
        this.fromEmail = fromEmail == null || fromEmail.isBlank()
                ? "noreply@example.com"
                : fromEmail.trim();
        this.subject = subject == null || subject.isBlank()
                ? "Your magic link"
                : subject.trim();
        this.resendApiBaseUrl = sanitizeBaseUrl(resendApiBaseUrl, "https://api.resend.com");
        this.resendApiKey = resendApiKey == null ? "" : resendApiKey.trim();
        this.sendgridApiBaseUrl = sanitizeBaseUrl(sendgridApiBaseUrl, "https://api.sendgrid.com");
        this.sendgridApiKey = sendgridApiKey == null ? "" : sendgridApiKey.trim();
    }

    public boolean sendMagicLink(String email, String magicLink, Instant expiresAt) {
        if (!enabled || email == null || email.isBlank() || magicLink == null || magicLink.isBlank()) {
            return false;
        }
        String html = buildHtml(magicLink, expiresAt);
        return switch (provider) {
            case "resend" -> sendResend(email.trim(), html);
            case "sendgrid" -> sendSendgrid(email.trim(), html);
            default -> false;
        };
    }

    public boolean sendProvisioningReady(
            String email,
            String portalUrl,
            String planId,
            String apiKeyId,
            String apiKeySecret
    ) {
        if (!enabled || email == null || email.isBlank() || portalUrl == null || portalUrl.isBlank()) {
            return false;
        }
        String html = buildProvisioningHtml(portalUrl, planId, apiKeyId, apiKeySecret);
        return switch (provider) {
            case "resend" -> sendResend(email.trim(), html);
            case "sendgrid" -> sendSendgrid(email.trim(), html);
            default -> false;
        };
    }

    private boolean sendResend(String toEmail, String html) {
        if (resendApiKey.isBlank()) {
            return false;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", fromEmail);
        payload.put("to", List.of(toEmail));
        payload.put("subject", subject);
        payload.put("html", html);
        return postJson(
                resendApiBaseUrl + "/emails",
                payload,
                Map.of("Authorization", "Bearer " + resendApiKey),
                200,
                201
        );
    }

    private boolean sendSendgrid(String toEmail, String html) {
        if (sendgridApiKey.isBlank()) {
            return false;
        }
        Map<String, Object> to = Map.of("email", toEmail);
        Map<String, Object> personalization = Map.of("to", List.of(to));
        Map<String, Object> from = Map.of("email", fromEmail);
        Map<String, Object> content = Map.of("type", "text/html", "value", html);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("personalizations", List.of(personalization));
        payload.put("from", from);
        payload.put("subject", subject);
        payload.put("content", List.of(content));
        return postJson(
                sendgridApiBaseUrl + "/v3/mail/send",
                payload,
                Map.of("Authorization", "Bearer " + sendgridApiKey),
                202
        );
    }

    private boolean postJson(
            String url,
            Map<String, Object> payload,
            Map<String, String> extraHeaders,
            int... acceptedStatuses
    ) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "application/json");
            for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                builder.header(entry.getKey(), entry.getValue());
            }
            HttpRequest request = builder.POST(HttpRequest.BodyPublishers.ofString(
                    mapper.writeValueAsString(payload)
            )).build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            for (int status : acceptedStatuses) {
                if (response.statusCode() == status) {
                    return true;
                }
            }
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String buildHtml(String magicLink, Instant expiresAt) {
        String expires = expiresAt == null ? "" : expiresAt.truncatedTo(ChronoUnit.SECONDS).toString();
        return "<p>Use this link to sign in:</p>"
                + "<p><a href=\"" + escapeHtml(magicLink) + "\">Open portal</a></p>"
                + "<p>This link expires at " + escapeHtml(expires) + ".</p>";
    }

    private static String buildProvisioningHtml(
            String portalUrl,
            String planId,
            String apiKeyId,
            String apiKeySecret
    ) {
        StringBuilder html = new StringBuilder();
        html.append("<p>Your dataset access is ready.</p>")
                .append("<p><a href=\"").append(escapeHtml(portalUrl)).append("\">Open portal</a></p>");
        if (planId != null && !planId.isBlank()) {
            html.append("<p>Plan: <strong>").append(escapeHtml(planId)).append("</strong></p>");
        }
        if (apiKeyId != null && !apiKeyId.isBlank()) {
            html.append("<p>API key id: <code>").append(escapeHtml(apiKeyId)).append("</code></p>");
        }
        if (apiKeySecret != null && !apiKeySecret.isBlank()) {
            html.append("<p>API key secret (shown once): <code>")
                    .append(escapeHtml(apiKeySecret))
                    .append("</code></p>");
        }
        return html.toString();
    }

    private static String sanitizeBaseUrl(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim().replaceAll("/+$", "");
    }

    private static String escapeHtml(String raw) {
        if (raw == null) {
            return "";
        }
        return raw
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
