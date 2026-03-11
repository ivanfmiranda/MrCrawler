package com.example.autocrawlerdatasetgenerator.model;

public record ApiKeyUsageRow(
        String endpointGroup,
        long requestCount,
        long bytesOut,
        long exportRequestCount,
        String lastRequestAt
) {
}
