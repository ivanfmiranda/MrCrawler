package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingCheckoutResult;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingWebhookResult;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BillingServiceTest {

    @Test
    void checkoutShouldUseMockProviderWhenStripeIsNotConfigured() {
        ApiAccessService access = mock(ApiAccessService.class);
        PortalEmailService portalEmailService = mock(PortalEmailService.class);
        when(access.isEnabled()).thenReturn(true);
        when(access.customerById("cust-1")).thenReturn(Optional.of(
                new BillingCustomerSummary(
                        "cust-1",
                        "owner",
                        "pro",
                        null,
                        "active",
                        "2026-02-01T00:00:00Z",
                        "2026-03-01T00:00:00Z",
                        "2026-03-04T00:00:00Z",
                        false,
                        "2026-02-01T00:00:00Z",
                        "2026-02-01T00:00:00Z"
                )
        ));
        when(access.planById("pro")).thenReturn(Optional.of(
                new BillingPlanSummary(
                        "pro",
                        "Pro",
                        14900,
                        100,
                        90,
                        10,
                        200,
                        1_000_000L,
                        4,
                        100,
                        200,
                        true,
                        "price_123",
                        true,
                        "2026-02-01T00:00:00Z"
                )
        ));

        BillingService service = new BillingService(
                access,
                portalEmailService,
                true,
                "stripe",
                "https://api.stripe.com",
                "",
                "",
                "http://localhost:8080",
                3,
                true,
                "http://localhost:8080/portal"
        );

        BillingCheckoutRequest request = new BillingCheckoutRequest();
        request.setCustomerId("cust-1");
        request.setPlanId("pro");
        request.setSuccessUrl("https://ok");
        request.setCancelUrl("https://cancel");

        BillingCheckoutResult result = service.createCheckout(request);
        assertEquals("mock", result.provider());
        assertTrue(result.checkoutUrl().contains("/billing/mock/checkout/"));
    }

    @Test
    void webhookShouldRejectInvalidJson() {
        ApiAccessService access = mock(ApiAccessService.class);
        PortalEmailService portalEmailService = mock(PortalEmailService.class);
        when(access.isEnabled()).thenReturn(true);

        BillingService service = new BillingService(
                access,
                portalEmailService,
                true,
                "stripe",
                "https://api.stripe.com",
                "sk_test",
                "whsec_test",
                "http://localhost:8080",
                3,
                true,
                "http://localhost:8080/portal"
        );

        BillingWebhookResult result = service.handleStripeWebhook("t=1,v1=abc", "{invalid");
        assertFalse(result.accepted());
        assertEquals("ERROR", result.status());
    }

    @Test
    void webhookShouldRejectInvalidSignatureWhenSecretIsConfigured() {
        ApiAccessService access = mock(ApiAccessService.class);
        PortalEmailService portalEmailService = mock(PortalEmailService.class);
        when(access.isEnabled()).thenReturn(true);
        doNothing().when(access).recordBillingEvent(any(), any(), any(), any(), any(), any());

        BillingService service = new BillingService(
                access,
                portalEmailService,
                true,
                "stripe",
                "https://api.stripe.com",
                "sk_test",
                "whsec_test",
                "http://localhost:8080",
                3,
                true,
                "http://localhost:8080/portal"
        );

        BillingWebhookResult result = service.handleStripeWebhook("t=1,v1=wrong", "{\"id\":\"evt_1\",\"type\":\"x\"}");
        assertFalse(result.accepted());
        assertEquals("REJECTED", result.status());
    }

    @Test
    void webhookCheckoutShouldAutoProvisionFulfillment() {
        ApiAccessService access = mock(ApiAccessService.class);
        PortalEmailService portalEmailService = mock(PortalEmailService.class);
        when(access.isEnabled()).thenReturn(true);
        when(access.customerById("11111111-1111-1111-1111-111111111111")).thenReturn(Optional.of(
                new BillingCustomerSummary(
                        "11111111-1111-1111-1111-111111111111",
                        "owner@example.com",
                        "pro",
                        null,
                        "active",
                        "2026-02-01T00:00:00Z",
                        "2026-03-01T00:00:00Z",
                        "2026-03-04T00:00:00Z",
                        false,
                        "2026-02-01T00:00:00Z",
                        "2026-02-01T00:00:00Z"
                )
        ));
        when(access.isBillingFulfillmentCompleted("evt_checkout_1")).thenReturn(false);
        when(access.tenantIdForOwner("owner@example.com")).thenReturn(Optional.of("22222222-2222-2222-2222-222222222222"));
        when(access.firstActiveKeyForCustomer("11111111-1111-1111-1111-111111111111")).thenReturn(Optional.empty());
        when(access.createProvisioningKey("11111111-1111-1111-1111-111111111111", "pro", "default"))
                .thenReturn(Optional.of(new com.example.autocrawlerdatasetgenerator.model.ApiKeyIssueResult(
                        "33333333-3333-3333-3333-333333333333",
                        "ak_test",
                        "ak_secret",
                        "default",
                        "owner@example.com",
                        "11111111-1111-1111-1111-111111111111",
                        "pro",
                        true,
                        1000,
                        800,
                        100,
                        1_000_000L,
                        4,
                        120,
                        200,
                        200,
                        true,
                        "2026-02-24T00:00:00Z",
                        null
                )));
        when(portalEmailService.sendProvisioningReady(any(), any(), any(), any(), any())).thenReturn(true);

        BillingService service = new BillingService(
                access,
                portalEmailService,
                true,
                "stripe",
                "https://api.stripe.com",
                "",
                "",
                "http://localhost:8080",
                3,
                true,
                "http://localhost:8080/portal"
        );

        String payload = """
                {
                  "id":"evt_checkout_1",
                  "type":"checkout.session.completed",
                  "data":{
                    "object":{
                      "customer":"cus_123",
                      "expires_at":1730400000,
                      "metadata":{
                        "customerId":"11111111-1111-1111-1111-111111111111",
                        "planId":"pro"
                      }
                    }
                  }
                }
                """;
        BillingWebhookResult result = service.handleStripeWebhook(null, payload);
        assertTrue(result.accepted());
        verify(access).recordBillingFulfillment(
                eq("evt_checkout_1"),
                eq("11111111-1111-1111-1111-111111111111"),
                eq("owner@example.com"),
                eq("22222222-2222-2222-2222-222222222222"),
                eq("pro"),
                eq("33333333-3333-3333-3333-333333333333"),
                eq("SUCCESS"),
                any()
        );
    }
}
