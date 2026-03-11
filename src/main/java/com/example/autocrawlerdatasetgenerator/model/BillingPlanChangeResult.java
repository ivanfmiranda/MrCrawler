package com.example.autocrawlerdatasetgenerator.model;

public record BillingPlanChangeResult(
        String customerId,
        String oldPlanId,
        String newPlanId,
        String applyMode,
        String effectiveAt,
        String subscriptionStatus
) {
}
