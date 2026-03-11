package com.example.autocrawlerdatasetgenerator.model;

public record RunProductExtractedSample(
        String id,
        String url,
        String title,
        String brand,
        double qualityScore,
        boolean readyMarketplaceMl,
        int codesCount,
        int evidenceCount
) {
}
