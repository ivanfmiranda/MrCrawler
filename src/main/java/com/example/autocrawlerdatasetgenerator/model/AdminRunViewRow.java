package com.example.autocrawlerdatasetgenerator.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

public record AdminRunViewRow(
        String runId,
        String datasetName,
        int datasetVersion,
        String extractionMode,
        String status,
        String startedAt,
        String endedAt,
        long rowsIn,
        long rowsOut,
        String gate,
        String gateStatus,
        Double productRate,
        Double avgScore,
        String outputPath,
        String manifestPath,
        String reportPath,
        boolean openable,
        boolean fromArtifacts
) {
    public String runShort() {
        String value = runId == null ? "" : runId.trim();
        if (value.length() <= 8) {
            return value;
        }
        return value.substring(0, 8);
    }

    public String durationText() {
        Instant start = parseInstant(startedAt);
        Instant end = parseInstant(endedAt);
        if (start == null || end == null || end.isBefore(start)) {
            return "-";
        }
        long seconds = Math.max(0L, Duration.between(start, end).getSeconds());
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        long remSeconds = seconds % 60;
        if (minutes < 60) {
            return minutes + "m " + remSeconds + "s";
        }
        long hours = minutes / 60;
        long remMinutes = minutes % 60;
        return hours + "h " + remMinutes + "m";
    }

    public String productRateText() {
        if (productRate == null || productRate.isNaN()) {
            return "-";
        }
        return String.format(Locale.ROOT, "%.2f%%", productRate * 100d);
    }

    public String avgScoreText() {
        if (avgScore == null || avgScore.isNaN()) {
            return "-";
        }
        return String.format(Locale.ROOT, "%.3f", avgScore);
    }

    private static Instant parseInstant(String iso) {
        if (iso == null || iso.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(iso.trim());
        } catch (Exception ignored) {
            return null;
        }
    }
}
