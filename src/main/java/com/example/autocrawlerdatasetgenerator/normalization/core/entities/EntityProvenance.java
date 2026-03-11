package com.example.autocrawlerdatasetgenerator.normalization.core.entities;

public record EntityProvenance(
        String runId,
        String url,
        String chunkId,
        String extractorId
) {
    public static EntityProvenance of(String runId, String url, String chunkId, String extractorId) {
        return new EntityProvenance(
                normalize(runId),
                normalize(url),
                normalize(chunkId),
                normalize(extractorId)
        );
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        return normalized.isBlank() ? "" : normalized;
    }
}
