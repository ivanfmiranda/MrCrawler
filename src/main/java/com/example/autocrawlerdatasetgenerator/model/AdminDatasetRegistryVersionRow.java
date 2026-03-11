package com.example.autocrawlerdatasetgenerator.model;

import java.util.Locale;

public record AdminDatasetRegistryVersionRow(
        int datasetVersion,
        String runId,
        String extractionMode,
        long rowsIn,
        long rowsOut,
        Double readyRate,
        String gateStatus,
        String startedAt,
        String sourceDatasetPath,
        String manifestPath,
        String reportPath
) {
    public String runShort() {
        String value = runId == null ? "" : runId.trim();
        if (value.length() <= 8) {
            return value;
        }
        return value.substring(0, 8);
    }

    public String readyRateText() {
        if (readyRate == null || readyRate.isNaN()) {
            return "-";
        }
        return String.format(Locale.ROOT, "%.1f%%", readyRate * 100d);
    }
}
