package com.example.autocrawlerdatasetgenerator.model;

public record BillingPlanSummary(
        String planId,
        String displayName,
        int monthlyPriceCents,
        int requestsPerDay,
        int searchesPerDay,
        int exportsPerDay,
        int maxResultsPerRequest,
        long bytesOutPerDay,
        int concurrentRequests,
        int requestsPerMinute,
        int burstCapacity,
        boolean exportAllowed,
        String stripePriceId,
        boolean enabled,
        String updatedAt
) {
}
