package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;

public record ApiKeyUsageSummary(
        String keyId,
        String usageDate,
        long totalRequests,
        long totalBytesOut,
        long totalExportRequests,
        List<ApiKeyUsageRow> groups
) {
}
