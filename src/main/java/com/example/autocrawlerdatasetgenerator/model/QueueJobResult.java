package com.example.autocrawlerdatasetgenerator.model;

public record QueueJobResult(
        String jobId,
        String jobType,
        String jobKey,
        String tenantId,
        String status,
        int attempts,
        int maxAttempts,
        String createdAt,
        String queuedAt,
        String startedAt,
        String timeoutAt,
        String heartbeatAt,
        String finishedAt,
        String workerId,
        String error,
        String resultJson
) {
}
