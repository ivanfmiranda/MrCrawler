package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;
import java.util.Locale;

public record AdminDatasetCatalogRow(
        String id,
        String url,
        String runId,
        int datasetVersion,
        String extractionMode,
        String contentType,
        double qualityScore,
        List<String> partNumbersDetected,
        List<String> partKeywords,
        List<String> vehicleBrands,
        List<String> modelsDetected,
        List<String> yearsDetected,
        String sourceDatasetPath,
        String manifestPath,
        String reportPath,
        String detailJson
) {
    public String runShort() {
        String value = runId == null ? "" : runId.trim();
        if (value.length() <= 8) {
            return value;
        }
        return value.substring(0, 8);
    }

    public String qualityScoreText() {
        return String.format(Locale.ROOT, "%.3f", qualityScore);
    }

    public String partNumbersPreview() {
        return preview(partNumbersDetected);
    }

    public String partKeywordsPreview() {
        return preview(partKeywords);
    }

    public String vehicleBrandsPreview() {
        return preview(vehicleBrands);
    }

    public String modelsPreview() {
        return preview(modelsDetected);
    }

    public String yearsPreview() {
        return preview(yearsDetected);
    }

    public boolean hasPartNumbers() {
        return partNumbersDetected != null && !partNumbersDetected.isEmpty();
    }

    private static String preview(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "-";
        }
        int max = Math.min(3, values.size());
        String joined = String.join(", ", values.subList(0, max));
        if (values.size() <= max) {
            return joined;
        }
        return joined + " +" + (values.size() - max);
    }
}
