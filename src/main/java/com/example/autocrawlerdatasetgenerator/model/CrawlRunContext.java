package com.example.autocrawlerdatasetgenerator.model;

public record CrawlRunContext(
        String runId,
        String datasetName,
        int datasetVersion,
        boolean persistedInMetadata
) {
}
