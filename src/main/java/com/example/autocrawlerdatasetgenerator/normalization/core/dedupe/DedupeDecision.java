package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

public record DedupeDecision(
        boolean duplicate,
        String fingerprint,
        String mergedIntoEntityId,
        double similarity,
        String strategy,
        String scope
) {
    public static DedupeDecision unique(String fingerprint, String entityId, String strategy, String scope) {
        return new DedupeDecision(false, normalize(fingerprint), normalize(entityId), 1.0d, normalize(strategy), normalizeScope(scope));
    }

    public static DedupeDecision duplicate(String fingerprint, String entityId, double similarity, String strategy, String scope) {
        return new DedupeDecision(true, normalize(fingerprint), normalize(entityId), similarity, normalize(strategy), normalizeScope(scope));
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        return normalized.isBlank() ? "" : normalized;
    }

    private static String normalizeScope(String value) {
        String normalized = normalize(value);
        return normalized.isBlank() ? "run" : normalized;
    }
}
