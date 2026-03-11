package com.example.autocrawlerdatasetgenerator.model;

public record RunChunkSample(
        String runId,
        String url,
        String title,
        String chunkText,
        String termsJson,
        String createdAt
) {
}
