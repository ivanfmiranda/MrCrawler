package com.example.autocrawlerdatasetgenerator.model;

public record LiveRunProgress(
        String runId,
        String datasetName,
        int datasetVersion,
        String status,
        String startedAt,
        String updatedAt,
        String finishedAt,
        long fetched,
        long fetchedOk,
        long fetchedFail,
        long chunksWritten,
        long queueDepth,
        long uniqueVisited,
        double pagesPerMinute,
        Long etaSeconds,
        String error,
        int maxPages
) {
}
