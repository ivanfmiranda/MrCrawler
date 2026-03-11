package com.example.autocrawlerdatasetgenerator.model;

public record SourceComplianceSnapshot(
        long id,
        String runId,
        String host,
        String snapshotType,
        String sourceUrl,
        String policyJson,
        Integer httpStatus,
        String contentSha256,
        String contentExcerpt,
        String capturedAt
) {
}
