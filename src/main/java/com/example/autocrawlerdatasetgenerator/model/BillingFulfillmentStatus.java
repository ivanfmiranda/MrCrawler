package com.example.autocrawlerdatasetgenerator.model;

public record BillingFulfillmentStatus(
        String eventId,
        String status,
        String message,
        String customerId,
        String owner,
        String tenantId,
        String planId,
        String apiKeyId,
        String updatedAt
) {
}
