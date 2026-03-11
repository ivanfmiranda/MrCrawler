package com.example.autocrawlerdatasetgenerator.model;

public enum CrawlMode {
    DISCOVER,
    PRODUCT_DETAIL;

    public static CrawlMode fromString(String raw, CrawlMode fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback == null ? DISCOVER : fallback;
        }
        try {
            return CrawlMode.valueOf(raw.trim().toUpperCase());
        } catch (Exception ignored) {
            return fallback == null ? DISCOVER : fallback;
        }
    }
}
