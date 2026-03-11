package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import java.util.Locale;

public record NormalizationInput(
        String runId,
        String chunkId,
        String url,
        String title,
        String contentType,
        String rawHtml,
        String rawText
) {
    public static NormalizationInput of(
            String url,
            String title,
            String contentType,
            String rawHtml,
            String rawText
    ) {
        return new NormalizationInput("", "", url, title, contentType, rawHtml, rawText);
    }

    public String safeText() {
        if (rawText != null && !rawText.isBlank()) {
            return rawText;
        }
        if (rawHtml != null && !rawHtml.isBlank()) {
            return rawHtml.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        }
        return "";
    }

    public boolean isHtml() {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        return ct.contains("html") || (rawHtml != null && !rawHtml.isBlank());
    }
}
