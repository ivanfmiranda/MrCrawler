package com.example.autocrawlerdatasetgenerator.model;

public record CrawlRunSummary(
        String runId,
        String datasetName,
        int datasetVersion,
        String status,
        int pagesFetched,
        int chunksWritten,
        String outputPath,
        String error,
        String startedAt,
        String finishedAt,
        String pauseRequestedAt,
        String cancelRequestedAt,
        String stoppedAt
) {
}
