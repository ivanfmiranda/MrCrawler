package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutResult;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerUpsertRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanChangeRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanChangeResult;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingPortalRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingPortalResult;
import com.example.autocrawlerdatasetgenerator.model.BillingWebhookResult;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.BillingService;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
public class BillingController {
    private final BillingService billingService;
    private final ApiAccessService apiAccessService;

    public BillingController(BillingService billingService, ApiAccessService apiAccessService) {
        this.billingService = billingService;
        this.apiAccessService = apiAccessService;
    }

    @GetMapping("/billing/plans")
    public ResponseEntity<List<BillingPlanSummary>> plans() {
        if (!billingService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(List.of());
        }
        return ResponseEntity.ok(billingService.listPlans());
    }

    @PostMapping("/billing/customers")
    public ResponseEntity<?> upsertCustomer(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid BillingCustomerUpsertRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            BillingCustomerSummary customer = billingService.upsertCustomer(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(customer);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid customer request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Failed to upsert customer.")));
        }
    }

    @GetMapping("/billing/customers/{customerId}")
    public ResponseEntity<?> customerById(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("customerId") String customerId
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        Optional<BillingCustomerSummary> customer = billingService.customerById(customerId);
        return customer.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Customer not found.")));
    }

    @GetMapping("/billing/customers/by-owner")
    public ResponseEntity<?> customerByOwner(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam("owner") String owner
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        Optional<BillingCustomerSummary> customer = billingService.customerByOwner(owner);
        return customer.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Customer not found.")));
    }

    @PostMapping("/billing/customers/{customerId}/plan")
    public ResponseEntity<?> changePlan(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("customerId") String customerId,
            @RequestBody @Valid BillingPlanChangeRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        Optional<BillingPlanChangeResult> changed = billingService.changePlan(customerId, request);
        return changed.<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Customer or plan not found.")));
    }

    @PostMapping("/billing/checkout")
    public ResponseEntity<?> checkout(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid BillingCheckoutRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            BillingCheckoutResult result = billingService.createCheckout(request);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid checkout request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Checkout unavailable.")));
        }
    }

    @PostMapping("/billing/portal")
    public ResponseEntity<?> portal(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid BillingPortalRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            BillingPortalResult result = billingService.createPortal(request);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid portal request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Portal unavailable.")));
        }
    }

    @PostMapping("/billing/webhooks/stripe")
    public ResponseEntity<BillingWebhookResult> stripeWebhook(
            @RequestHeader(value = "Stripe-Signature", required = false) String signature,
            @RequestBody(required = false) String payload
    ) {
        if (!billingService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new BillingWebhookResult(false, "", "", "DISABLED", "Billing is disabled."));
        }
        BillingWebhookResult result = billingService.handleStripeWebhook(signature, payload);
        HttpStatus status = result.accepted() ? HttpStatus.OK : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(result);
    }

    @GetMapping("/billing/fulfillment")
    public ResponseEntity<?> fulfillmentStatus(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam("eventId") String eventId
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return apiAccessService.billingFulfillmentByEvent(eventId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Fulfillment event not found.")));
    }

    private ResponseEntity<Map<String, String>> validateAdmin(String adminToken) {
        if (!billingService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Billing is disabled."));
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
