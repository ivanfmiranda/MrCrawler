package com.example.autocrawlerdatasetgenerator.model;

public record BillingWebhookResult(
        boolean accepted,
        String eventId,
        String eventType,
        String status,
        String message
) {
}
