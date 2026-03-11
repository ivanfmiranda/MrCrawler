package com.example.autocrawlerdatasetgenerator.model;

public record DatasetChunkSearchHit(
        String datasetName,
        int datasetVersion,
        String url,
        String title,
        String chunk,
        String termsJson,
        Double rank
) {
}
