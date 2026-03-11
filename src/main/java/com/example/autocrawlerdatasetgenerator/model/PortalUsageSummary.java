package com.example.autocrawlerdatasetgenerator.model;

public record PortalUsageSummary(
        String owner,
        String usageDate,
        long totalRequests,
        long totalBytesOut,
        long totalExportRequests
) {
}
