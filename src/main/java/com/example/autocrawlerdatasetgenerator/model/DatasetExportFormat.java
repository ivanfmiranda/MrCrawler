package com.example.autocrawlerdatasetgenerator.model;

import java.util.Locale;

public enum DatasetExportFormat {
    JSONL("jsonl", "application/x-ndjson", ".jsonl"),
    PARQUET("parquet", "application/octet-stream", ".parquet");

    private final String wire;
    private final String contentType;
    private final String extension;

    DatasetExportFormat(String wire, String contentType, String extension) {
        this.wire = wire;
        this.contentType = contentType;
        this.extension = extension;
    }

    public String wire() {
        return wire;
    }

    public String contentType() {
        return contentType;
    }

    public String extension() {
        return extension;
    }

    public static DatasetExportFormat fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return JSONL;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (DatasetExportFormat value : values()) {
            if (value.wire.equals(normalized) || value.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Unsupported export format: " + raw);
    }
}
