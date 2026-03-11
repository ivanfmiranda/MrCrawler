package com.example.autocrawlerdatasetgenerator.model;

public record SourcePolicySummary(
        String host,
        String sourceTermsUrl,
        String sourceAttribution,
        String tosUrl,
        boolean allowCrawl,
        boolean requireRobots,
        String legalBasis,
        String takedownStatus,
        String takedownRequestedAt,
        String takedownResolvedAt,
        String notes,
        String updatedAt
) {
}
