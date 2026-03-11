package com.example.autocrawlerdatasetgenerator.model;

public record RunFailureSample(
        String runId,
        String url,
        int fetchStatus,
        boolean fetchOk,
        long latencyMs,
        Long responseBytes,
        String reasonSkipped,
        String recordedAt
) {
}
