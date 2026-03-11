package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutResult;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerSummary;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyIssueResult;
import com.example.autocrawlerdatasetgenerator.model.ApiKeySummary;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerUpsertRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanChangeRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanChangeResult;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingPortalRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingPortalResult;
import com.example.autocrawlerdatasetgenerator.model.BillingWebhookResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class BillingService {
    private final ApiAccessService apiAccessService;
    private final PortalEmailService portalEmailService;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final boolean enabled;
    private final String provider;
    private final String stripeApiBaseUrl;
    private final String stripeSecretKey;
    private final String stripeWebhookSecret;
    private final String mockBaseUrl;
    private final int gracePeriodDays;
    private final boolean autoProvisionEnabled;
    private final String portalBaseUrl;

    public BillingService(
            ApiAccessService apiAccessService,
            PortalEmailService portalEmailService,
            @Value("${crawler.billing.enabled:true}") boolean billingEnabled,
            @Value("${crawler.billing.provider:stripe}") String provider,
            @Value("${crawler.billing.stripe.api-base-url:https://api.stripe.com}") String stripeApiBaseUrl,
            @Value("${crawler.billing.stripe.secret-key:}") String stripeSecretKey,
            @Value("${crawler.billing.stripe.webhook-secret:}") String stripeWebhookSecret,
            @Value("${crawler.billing.mock-base-url:http://localhost:8080}") String mockBaseUrl,
            @Value("${crawler.billing.default-grace-days:3}") int gracePeriodDays,
            @Value("${crawler.billing.auto-provision.enabled:true}") boolean autoProvisionEnabled,
            @Value("${crawler.portal.magic-link-base-url:http://localhost:8080/portal}") String portalBaseUrl
    ) {
        this.apiAccessService = apiAccessService;
        this.portalEmailService = portalEmailService;
        this.enabled = billingEnabled && apiAccessService.isEnabled();
        this.provider = provider == null || provider.isBlank() ? "stripe" : provider.trim().toLowerCase(Locale.ROOT);
        this.stripeApiBaseUrl = stripeApiBaseUrl == null || stripeApiBaseUrl.isBlank()
                ? "https://api.stripe.com"
                : stripeApiBaseUrl.trim();
        this.stripeSecretKey = stripeSecretKey == null ? "" : stripeSecretKey.trim();
        this.stripeWebhookSecret = stripeWebhookSecret == null ? "" : stripeWebhookSecret.trim();
        this.mockBaseUrl = mockBaseUrl == null || mockBaseUrl.isBlank()
                ? "http://localhost:8080"
                : mockBaseUrl.trim().replaceAll("/+$", "");
        this.gracePeriodDays = Math.max(0, gracePeriodDays);
        this.autoProvisionEnabled = autoProvisionEnabled;
        this.portalBaseUrl = portalBaseUrl == null || portalBaseUrl.isBlank()
                ? "http://localhost:8080/portal"
                : portalBaseUrl.trim().replaceAll("/+$", "");
    }

    public boolean isEnabled() {
        return enabled;
    }

    public List<BillingPlanSummary> listPlans() {
        return apiAccessService.listPlans();
    }

    public Optional<BillingCustomerSummary> customerById(String customerId) {
        return apiAccessService.customerById(customerId);
    }

    public Optional<BillingCustomerSummary> customerByOwner(String owner) {
        return apiAccessService.customerByOwner(owner);
    }

    public BillingCustomerSummary upsertCustomer(BillingCustomerUpsertRequest request) {
        return apiAccessService.upsertCustomer(request);
    }

    public Optional<BillingPlanChangeResult> changePlan(String customerId, BillingPlanChangeRequest request) {
        if (!enabled || request == null || request.getPlanId() == null || request.getPlanId().isBlank()) {
            return Optional.empty();
        }
        return apiAccessService.changeCustomerPlan(
                customerId,
                request.getPlanId(),
                request.isApplyNow(),
                request.getReason()
        );
    }

    public BillingCheckoutResult createCheckout(BillingCheckoutRequest request) {
        requireEnabled();
        if (request == null || request.getCustomerId() == null || request.getCustomerId().isBlank()) {
            throw new IllegalArgumentException("customerId is required.");
        }
        if (request.getPlanId() == null || request.getPlanId().isBlank()) {
            throw new IllegalArgumentException("planId is required.");
        }
        if (request.getSuccessUrl() == null || request.getSuccessUrl().isBlank()
                || request.getCancelUrl() == null || request.getCancelUrl().isBlank()) {
            throw new IllegalArgumentException("successUrl and cancelUrl are required.");
        }

        BillingCustomerSummary customer = apiAccessService.customerById(request.getCustomerId())
                .orElseThrow(() -> new IllegalArgumentException("Customer not found."));
        BillingPlanSummary plan = apiAccessService.planById(request.getPlanId())
                .orElseThrow(() -> new IllegalArgumentException("Plan not found."));
        if (!plan.enabled()) {
            throw new IllegalArgumentException("Plan is disabled.");
        }

        if (isStripeReady() && plan.stripePriceId() != null && !plan.stripePriceId().isBlank()) {
            StripeSession stripeSession = createStripeCheckoutSession(customer, plan, request);
            return new BillingCheckoutResult(
                    "stripe",
                    stripeSession.url(),
                    stripeSession.id(),
                    customer.customerId(),
                    plan.planId()
            );
        }

        String ref = "mock_chk_" + UUID.randomUUID();
        String url = mockBaseUrl + "/billing/mock/checkout/" + ref;
        return new BillingCheckoutResult("mock", url, ref, customer.customerId(), plan.planId());
    }

    public BillingPortalResult createPortal(BillingPortalRequest request) {
        requireEnabled();
        if (request == null || request.getCustomerId() == null || request.getCustomerId().isBlank()) {
            throw new IllegalArgumentException("customerId is required.");
        }
        if (request.getReturnUrl() == null || request.getReturnUrl().isBlank()) {
            throw new IllegalArgumentException("returnUrl is required.");
        }
        BillingCustomerSummary customer = apiAccessService.customerById(request.getCustomerId())
                .orElseThrow(() -> new IllegalArgumentException("Customer not found."));

        if (isStripeReady() && customer.stripeCustomerId() != null && !customer.stripeCustomerId().isBlank()) {
            StripeSession portalSession = createStripePortalSession(customer.stripeCustomerId(), request.getReturnUrl());
            return new BillingPortalResult("stripe", portalSession.url(), portalSession.id(), customer.customerId());
        }

        String ref = "mock_portal_" + UUID.randomUUID();
        String url = mockBaseUrl + "/billing/mock/portal/" + ref;
        return new BillingPortalResult("mock", url, ref, customer.customerId());
    }

    public BillingWebhookResult handleStripeWebhook(String signatureHeader, String payloadJson) {
        requireEnabled();
        String payload = payloadJson == null ? "{}" : payloadJson;
        Map<String, Object> event;
        try {
            event = mapper.readValue(payload, Map.class);
        } catch (Exception e) {
            return new BillingWebhookResult(false, "", "", "ERROR", "Invalid JSON payload.");
        }

        String eventId = asText(event.get("id"), "evt_" + UUID.randomUUID());
        String eventType = asText(event.get("type"), "unknown");

        if (isStripeReady() && !stripeWebhookSecret.isBlank()) {
            if (!isStripeSignatureValid(signatureHeader, payload)) {
                apiAccessService.recordBillingEvent(eventId, "stripe", eventType, payload, "REJECTED", "Invalid signature");
                return new BillingWebhookResult(false, eventId, eventType, "REJECTED", "Invalid signature.");
            }
        }

        try {
            processStripeEvent(eventId, eventType, event);
            apiAccessService.recordBillingEvent(eventId, "stripe", eventType, payload, "PROCESSED", null);
            return new BillingWebhookResult(true, eventId, eventType, "PROCESSED", "Webhook processed.");
        } catch (Exception e) {
            apiAccessService.recordBillingEvent(eventId, "stripe", eventType, payload, "ERROR", e.getMessage());
            return new BillingWebhookResult(false, eventId, eventType, "ERROR", e.getMessage());
        }
    }

    private void processStripeEvent(String eventId, String eventType, Map<String, Object> event) {
        Map<String, Object> data = asMap(event.get("data"));
        Map<String, Object> object = asMap(data.get("object"));
        if (object.isEmpty()) {
            return;
        }

        if ("checkout.session.completed".equals(eventType)) {
            String customerId = asText(asMap(object.get("metadata")).get("customerId"), "");
            String planId = asText(asMap(object.get("metadata")).get("planId"), "");
            String stripeCustomerId = asText(object.get("customer"), "");

            if (!customerId.isBlank() && !stripeCustomerId.isBlank()) {
                apiAccessService.attachStripeCustomer(customerId, stripeCustomerId);
            }
            if (!customerId.isBlank() && !planId.isBlank()) {
                apiAccessService.changeCustomerPlan(customerId, planId, true, "CHECKOUT_COMPLETED");
            }
            if (!customerId.isBlank()) {
                Instant periodEnd = epochSecondsToInstant(asLong(object.get("expires_at"), 0L));
                Instant grace = periodEnd == null ? null : periodEnd.plusSeconds((long) gracePeriodDays * 24L * 60L * 60L);
                apiAccessService.updateSubscriptionStatus(customerId, "active", periodEnd, grace, false);
                autoProvisionCheckout(eventId, customerId, planId);
            }
            return;
        }

        if ("customer.subscription.updated".equals(eventType) || "customer.subscription.created".equals(eventType)) {
            String stripeCustomerId = asText(object.get("customer"), "");
            Optional<BillingCustomerSummary> customerOpt = apiAccessService.customerByStripeCustomerId(stripeCustomerId);
            if (customerOpt.isEmpty()) {
                return;
            }
            BillingCustomerSummary customer = customerOpt.get();
            String status = asText(object.get("status"), "active");
            Instant periodEnd = epochSecondsToInstant(asLong(object.get("current_period_end"), 0L));
            Instant grace = periodEnd == null ? null : periodEnd.plusSeconds((long) gracePeriodDays * 24L * 60L * 60L);
            boolean cancelAtPeriodEnd = asBoolean(object.get("cancel_at_period_end"), false);
            apiAccessService.updateSubscriptionStatus(customer.customerId(), status, periodEnd, grace, cancelAtPeriodEnd);

            String stripePriceId = extractStripePriceId(object);
            if (!stripePriceId.isBlank()) {
                apiAccessService.planIdByStripePriceId(stripePriceId)
                        .ifPresent(planId -> apiAccessService.changeCustomerPlan(
                                customer.customerId(),
                                planId,
                                true,
                                "SUBSCRIPTION_UPDATED"
                        ));
            }
            return;
        }

        if ("customer.subscription.deleted".equals(eventType)) {
            String stripeCustomerId = asText(object.get("customer"), "");
            apiAccessService.customerByStripeCustomerId(stripeCustomerId).ifPresent(customer -> {
                Instant grace = Instant.now().plusSeconds((long) gracePeriodDays * 24L * 60L * 60L);
                apiAccessService.updateSubscriptionStatus(
                        customer.customerId(),
                        "canceled",
                        Instant.now(),
                        grace,
                        true
                );
            });
        }
    }

    private void autoProvisionCheckout(String eventId, String customerId, String planId) {
        if (!autoProvisionEnabled || customerId == null || customerId.isBlank()) {
            return;
        }
        if (eventId != null && !eventId.isBlank() && apiAccessService.isBillingFulfillmentCompleted(eventId)) {
            return;
        }

        BillingCustomerSummary customer = apiAccessService.customerById(customerId).orElse(null);
        if (customer == null) {
            apiAccessService.recordBillingFulfillment(
                    eventId,
                    customerId,
                    null,
                    null,
                    planId,
                    null,
                    "ERROR",
                    "Customer not found for provisioning."
            );
            return;
        }
        String effectivePlan = planId == null || planId.isBlank() ? customer.planId() : planId;
        String tenantId = apiAccessService.tenantIdForOwner(customer.owner()).orElse(null);

        ApiKeyIssueResult issued = null;
        Optional<ApiKeySummary> existing = apiAccessService.firstActiveKeyForCustomer(customer.customerId());
        if (existing.isEmpty()) {
            issued = apiAccessService.createProvisioningKey(customer.customerId(), effectivePlan, "default")
                    .orElse(null);
        }

        String keyId = issued == null ? existing.map(ApiKeySummary::keyId).orElse(null) : issued.keyId();
        String message = issued == null
                ? "Fulfillment completed with existing API key."
                : "Fulfillment completed with new API key.";
        apiAccessService.recordBillingFulfillment(
                eventId,
                customer.customerId(),
                customer.owner(),
                tenantId,
                effectivePlan,
                keyId,
                "SUCCESS",
                message
        );

        String keySecret = issued == null ? null : issued.apiKey();
        boolean emailSent = portalEmailService.sendProvisioningReady(
                customer.owner(),
                portalBaseUrl,
                effectivePlan,
                keyId,
                keySecret
        );
        if (!emailSent) {
            apiAccessService.recordBillingFulfillment(
                    eventId,
                    customer.customerId(),
                    customer.owner(),
                    tenantId,
                    effectivePlan,
                    keyId,
                    "SUCCESS",
                    message + " Email delivery pending."
            );
        }
    }

    private StripeSession createStripeCheckoutSession(
            BillingCustomerSummary customer,
            BillingPlanSummary plan,
            BillingCheckoutRequest request
    ) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("mode", "subscription");
        form.put("success_url", request.getSuccessUrl());
        form.put("cancel_url", request.getCancelUrl());
        form.put("line_items[0][price]", plan.stripePriceId());
        form.put("line_items[0][quantity]", "1");
        form.put("metadata[customerId]", customer.customerId());
        form.put("metadata[planId]", plan.planId());
        if (customer.stripeCustomerId() != null && !customer.stripeCustomerId().isBlank()) {
            form.put("customer", customer.stripeCustomerId());
        }

        Map<String, Object> response = stripePostForm("/v1/checkout/sessions", form);
        String id = asText(response.get("id"), "");
        String url = asText(response.get("url"), "");
        if (id.isBlank() || url.isBlank()) {
            throw new IllegalStateException("Stripe checkout response is missing id/url.");
        }
        return new StripeSession(id, url);
    }

    private StripeSession createStripePortalSession(String stripeCustomerId, String returnUrl) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("customer", stripeCustomerId);
        form.put("return_url", returnUrl);

        Map<String, Object> response = stripePostForm("/v1/billing_portal/sessions", form);
        String id = asText(response.get("id"), "");
        String url = asText(response.get("url"), "");
        if (id.isBlank() || url.isBlank()) {
            throw new IllegalStateException("Stripe portal response is missing id/url.");
        }
        return new StripeSession(id, url);
    }

    private Map<String, Object> stripePostForm(String path, Map<String, String> form) {
        if (!isStripeReady()) {
            throw new IllegalStateException("Stripe is not configured.");
        }
        try {
            List<String> parts = new ArrayList<>();
            for (Map.Entry<String, String> entry : form.entrySet()) {
                parts.add(urlEncode(entry.getKey()) + "=" + urlEncode(entry.getValue()));
            }
            String payload = String.join("&", parts);
            HttpRequest request = HttpRequest.newBuilder(URI.create(stripeApiBaseUrl + path))
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .header("Authorization", "Bearer " + stripeSecretKey)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Stripe API error (" + response.statusCode() + "): " + response.body());
            }
            return mapper.readValue(response.body(), Map.class);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to call Stripe API: " + e.getMessage(), e);
        }
    }

    private boolean isStripeReady() {
        return "stripe".equals(provider) && !stripeSecretKey.isBlank();
    }

    private boolean isStripeSignatureValid(String signatureHeader, String payload) {
        if (stripeWebhookSecret.isBlank() || signatureHeader == null || signatureHeader.isBlank()) {
            return false;
        }
        String timestamp = "";
        String expectedSignature = "";
        String[] parts = signatureHeader.split(",");
        for (String part : parts) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if ("t".equals(kv[0])) {
                timestamp = kv[1];
            } else if ("v1".equals(kv[0])) {
                expectedSignature = kv[1];
            }
        }
        if (timestamp.isBlank() || expectedSignature.isBlank()) {
            return false;
        }
        String signedPayload = timestamp + "." + payload;
        String computed = hmacSha256Hex(stripeWebhookSecret, signedPayload);
        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.UTF_8),
                expectedSignature.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String hmacSha256Hex(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String extractStripePriceId(Map<String, Object> subscriptionObject) {
        Map<String, Object> items = asMap(subscriptionObject.get("items"));
        Object dataObj = items.get("data");
        if (!(dataObj instanceof List<?> data) || data.isEmpty()) {
            return "";
        }
        Object first = data.get(0);
        if (!(first instanceof Map<?, ?> firstMapRaw)) {
            return "";
        }
        Map<String, Object> firstMap = castMap(firstMapRaw);
        Map<String, Object> price = asMap(firstMap.get("price"));
        return asText(price.get("id"), "");
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new IllegalStateException("Billing is disabled.");
        }
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static Instant epochSecondsToInstant(long epochSeconds) {
        if (epochSeconds <= 0L) {
            return null;
        }
        return Instant.ofEpochSecond(epochSeconds);
    }

    private static long asLong(Object value, long fallback) {
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static boolean asBoolean(Object value, boolean fallback) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value == null) {
            return fallback;
        }
        String raw = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(raw)) {
            return true;
        }
        if ("false".equals(raw)) {
            return false;
        }
        return fallback;
    }

    private static String asText(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String raw = String.valueOf(value).trim();
        return raw.isBlank() ? fallback : raw;
    }

    private static Map<String, Object> asMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        return castMap(raw);
    }

    private static Map<String, Object> castMap(Map<?, ?> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
    }

    private record StripeSession(String id, String url) {
    }
}
