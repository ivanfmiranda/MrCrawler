package com.example.autocrawlerdatasetgenerator.model;

public record DatasetCatalogCard(
        String datasetName,
        String description,
        String domain,
        String sourceAttribution,
        String license,
        String termsOfUseUrl,
        String visibility,
        String crawlFrequency,
        String freshness,
        int latestVersion,
        int latestPublishedVersion,
        Double qualityScore,
        long samplePages,
        long sampleChunks,
        String lastUpdatedAt
) {
}
