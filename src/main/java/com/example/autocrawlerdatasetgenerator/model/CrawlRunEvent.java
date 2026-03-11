package com.example.autocrawlerdatasetgenerator.model;

public record CrawlRunEvent(
        long eventId,
        String runId,
        String level,
        String code,
        String message,
        String detailsJson,
        String createdAt
) {
}
