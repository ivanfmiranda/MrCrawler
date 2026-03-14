package com.example.autocrawlerdatasetgenerator.model;

public record RunProductExtractedSample(
        String id,
        String url,
        String title,
        String brand,
        String priceText,
        double qualityScore,
        boolean readyMarketplaceMl,
        boolean highConfidenceJsonLd,
        boolean hasUsefulCode,
        boolean hasThreeDimensions,
        int imageCount,
        int codesCount,
        int evidenceCount
) {
}
