package com.example.autocrawlerdatasetgenerator.model;

public record RunControlActionResult(
        String runId,
        String action,
        boolean accepted,
        boolean activeRun,
        boolean metadataUpdated,
        String message
) {
}
