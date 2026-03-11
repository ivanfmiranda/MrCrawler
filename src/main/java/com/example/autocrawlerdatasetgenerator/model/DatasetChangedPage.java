package com.example.autocrawlerdatasetgenerator.model;

public record DatasetChangedPage(
        String url,
        String fromHash,
        String toHash
) {
}
