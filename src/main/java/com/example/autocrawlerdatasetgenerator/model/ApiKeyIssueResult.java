package com.example.autocrawlerdatasetgenerator.model;

public record ApiKeyIssueResult(
        String keyId,
        String keyPrefix,
        String apiKey,
        String name,
        String owner,
        String customerId,
        String plan,
        boolean enabled,
        int dailyRequestQuota,
        int dailySearchQuota,
        int dailyExportQuota,
        long bytesOutPerDay,
        int concurrentRequests,
        int requestsPerMinute,
        int burstCapacity,
        int maxResultsPerRequest,
        boolean exportAllowed,
        String createdAt,
        String rotatedAt
) {
}
