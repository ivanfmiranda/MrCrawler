package com.example.autocrawlerdatasetgenerator.model;

public record DeadLetterJobResult(
        String jobId,
        String jobType,
        String jobKey,
        String tenantId,
        int attempts,
        int maxAttempts,
        String status,
        String error,
        String failedAt,
        int requeueCount,
        String lastRequeueAt
) {
}
