package com.example.autocrawlerdatasetgenerator.model;

public record DatasetExportJobResult(
        String exportId,
        String datasetName,
        int datasetVersion,
        String format,
        String status,
        String createdAt,
        String startedAt,
        String finishedAt,
        String checksumSha256,
        Long fileSizeBytes,
        String downloadUrl,
        String manifestUrl,
        String error
) {
}
