package tools.dataset;

import java.util.Locale;

public enum ExtractionMode {
    DISCOVER,
    COMPATIBLE;

    public static ExtractionMode fromString(String raw, ExtractionMode fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback == null ? DISCOVER : fallback;
        }
        try {
            return ExtractionMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ignored) {
            return fallback == null ? DISCOVER : fallback;
        }
    }
}

