package com.example.autocrawlerdatasetgenerator.model;

public record BillingCheckoutResult(
        String provider,
        String checkoutUrl,
        String referenceId,
        String customerId,
        String planId
) {
}
