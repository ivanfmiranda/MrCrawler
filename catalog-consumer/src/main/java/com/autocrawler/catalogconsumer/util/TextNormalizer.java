package com.autocrawler.catalogconsumer.util;

import java.util.Locale;

public final class TextNormalizer {
    private TextNormalizer() {
    }

    public static String safe(String value) {
        return value == null ? "" : value;
    }

    public static String compact(String value) {
        return safe(value).replaceAll("\\s+", " ").trim();
    }

    public static String normalizeToken(String value) {
        return compact(value).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    public static String normalizeSearch(String value) {
        String normalized = safe(value).toLowerCase(Locale.ROOT);
        normalized = normalized
                .replace('á', 'a').replace('à', 'a').replace('ã', 'a').replace('â', 'a')
                .replace('é', 'e').replace('ê', 'e')
                .replace('í', 'i')
                .replace('ó', 'o').replace('ô', 'o').replace('õ', 'o')
                .replace('ú', 'u')
                .replace('ç', 'c');
        return compact(normalized);
    }
}
