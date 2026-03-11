package com.example.autocrawlerdatasetgenerator.model;

public record BillingCustomerSummary(
        String customerId,
        String owner,
        String planId,
        String stripeCustomerId,
        String subscriptionStatus,
        String currentPeriodStart,
        String currentPeriodEnd,
        String graceUntil,
        boolean cancelAtPeriodEnd,
        String createdAt,
        String updatedAt
) {
}
