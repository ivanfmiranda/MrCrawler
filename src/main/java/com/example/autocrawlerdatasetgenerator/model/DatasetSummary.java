package com.example.autocrawlerdatasetgenerator.model;

public record DatasetSummary(
        String datasetName,
        String description,
        String domain,
        String owner,
        String crawlFrequency,
        String visibility,
        String license,
        String termsOfUseUrl,
        String sourceAttribution,
        String lastUpdate,
        int latestVersion,
        int latestPublishedVersion,
        Double qualityScore,
        String updatedAt
) {
}
