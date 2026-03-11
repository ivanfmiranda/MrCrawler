package com.example.autocrawlerdatasetgenerator.model;

public record RunControlStatusResult(
        String runId,
        boolean active,
        boolean pauseRequested,
        boolean cancelRequested,
        String pauseRequestedAt,
        String cancelRequestedAt,
        String status,
        String startedAt,
        String stoppedAt,
        String finishedAt
) {
}
