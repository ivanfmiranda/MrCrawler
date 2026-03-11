package com.example.autocrawlerdatasetgenerator.model;

public record DatasetVersionSummary(
        String datasetName,
        int datasetVersion,
        String runId,
        String status,
        String outputPath,
        int pagesFetched,
        int chunksWritten,
        Double qualityScore,
        String publishStatus,
        String publishReason,
        String publishedAt,
        String startedAt,
        String finishedAt,
        String createdAt,
        String source,
        String sourceRef
) {
}
