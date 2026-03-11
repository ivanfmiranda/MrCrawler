package com.example.autocrawlerdatasetgenerator.model;

public record DatasetOpsStatus(
        String datasetName,
        int latestVersion,
        int latestPublishedVersion,
        String publishStatus,
        String publishReason,
        Double qualityScore,
        String lastUpdate,
        long freshnessHours
) {
}
