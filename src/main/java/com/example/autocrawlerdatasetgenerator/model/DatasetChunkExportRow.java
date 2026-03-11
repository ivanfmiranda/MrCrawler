package com.example.autocrawlerdatasetgenerator.model;

public record DatasetChunkExportRow(
        String datasetName,
        int datasetVersion,
        String runId,
        String chunkId,
        String url,
        String title,
        String chunkText,
        String termsJson,
        String chunkSha,
        String createdAt
) {
}
