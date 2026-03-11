package com.example.autocrawlerdatasetgenerator.model;

public record DatasetPageSummary(
        String datasetName,
        int datasetVersion,
        String url,
        String title,
        int chunks,
        String lastSeenAt
) {
}
