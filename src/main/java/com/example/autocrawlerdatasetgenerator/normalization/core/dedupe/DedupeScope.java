package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import java.util.Locale;

public enum DedupeScope {
    RUN,
    GLOBAL;

    public static DedupeScope fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return RUN;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "global" -> GLOBAL;
            default -> RUN;
        };
    }
}
