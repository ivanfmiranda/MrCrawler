package com.example.autocrawlerdatasetgenerator.model;

public record BillingPortalResult(
        String provider,
        String portalUrl,
        String referenceId,
        String customerId
) {
}
