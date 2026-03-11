package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutResult;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingWebhookResult;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.BillingService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BillingControllerTest {

    @Test
    void plansShouldReturnServiceUnavailableWhenBillingDisabled() {
        BillingService billingService = mock(BillingService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(billingService.isEnabled()).thenReturn(false);

        BillingController controller = new BillingController(billingService, accessService);
        ResponseEntity<?> response = controller.plans();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
    }

    @Test
    void plansShouldReturnPlanListWhenEnabled() {
        BillingService billingService = mock(BillingService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(billingService.isEnabled()).thenReturn(true);
        when(billingService.listPlans()).thenReturn(List.of(
                new BillingPlanSummary(
                        "pro",
                        "Pro",
                        14900,
                        1000,
                        900,
                        100,
                        200,
                        1_000_000L,
                        4,
                        100,
                        200,
                        true,
                        "price_123",
                        true,
                        "2026-02-23T00:00:00Z"
                )
        ));

        BillingController controller = new BillingController(billingService, accessService);
        ResponseEntity<?> response = controller.plans();

        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void checkoutShouldReturnUnauthorizedWhenAdminTokenIsInvalid() {
        BillingService billingService = mock(BillingService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(billingService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("bad")).thenReturn(false);

        BillingController controller = new BillingController(billingService, accessService);
        BillingCheckoutRequest request = new BillingCheckoutRequest();
        request.setCustomerId("c1");
        request.setPlanId("pro");
        request.setSuccessUrl("https://ok");
        request.setCancelUrl("https://cancel");

        ResponseEntity<?> response = controller.checkout("bad", request);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void checkoutShouldReturnOkWhenRequestIsValid() {
        BillingService billingService = mock(BillingService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(billingService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(billingService.createCheckout(org.mockito.ArgumentMatchers.any(BillingCheckoutRequest.class)))
                .thenReturn(new BillingCheckoutResult("mock", "http://localhost/checkout/x", "ref-1", "c1", "pro"));

        BillingController controller = new BillingController(billingService, accessService);
        BillingCheckoutRequest request = new BillingCheckoutRequest();
        request.setCustomerId("c1");
        request.setPlanId("pro");
        request.setSuccessUrl("https://ok");
        request.setCancelUrl("https://cancel");

        ResponseEntity<?> response = controller.checkout("secret", request);
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void webhookShouldReturnBadRequestWhenRejected() {
        BillingService billingService = mock(BillingService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(billingService.isEnabled()).thenReturn(true);
        when(billingService.handleStripeWebhook(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new BillingWebhookResult(false, "evt_1", "customer.subscription.updated", "ERROR", "bad signature"));

        BillingController controller = new BillingController(billingService, accessService);
        ResponseEntity<BillingWebhookResult> response = controller.stripeWebhook("sig", "{}");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }
}
