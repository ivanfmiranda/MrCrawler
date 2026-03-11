package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AutoPartsHeuristics {
    static final Pattern EAN_PATTERN = Pattern.compile("(?i)\\b(?:ean|gtin)\\s*[:#-]?\\s*(\\d{8,14})\\b");
    static final Pattern CODE_PATTERN = Pattern.compile("(?i)\\b(?:codigo|c[oó]digo|part\\s*number|pn|oem)\\s*[:#-]?\\s*([a-z0-9\\-_/]{3,32})\\b");
    static final Pattern YEAR_RANGE_PATTERN = Pattern.compile("(?i)\\b(19\\d{2}|20\\d{2})\\s*[-/]\\s*(19\\d{2}|20\\d{2})\\b");

    static final List<String> BRANDS = List.of(
            "bosch", "ngk", "tecfil", "trw", "nakata", "cofap", "ina", "dayco",
            "continental", "mahle", "delphi", "schaeffler", "mte-thomson", "sabo"
    );

    static final List<String> VEHICLE_MODELS = List.of(
            "gol", "onix", "hb20", "corolla", "civic", "palio", "uno", "strada",
            "hilux", "s10", "ranger", "duster", "kicks", "compass"
    );

    private AutoPartsHeuristics() {
    }

    static String firstEan(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        Matcher matcher = EAN_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        Matcher loose = Pattern.compile("\\b\\d{13}\\b").matcher(text);
        return loose.find() ? loose.group() : "";
    }

    static String firstCode(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        Matcher matcher = CODE_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }

    static String firstBrand(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String low = text.toLowerCase(Locale.ROOT);
        for (String brand : BRANDS) {
            if (low.contains(brand)) {
                return brand;
            }
        }
        return "";
    }

    static Set<String> models(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        String low = text.toLowerCase(Locale.ROOT);
        Set<String> out = new LinkedHashSet<>();
        for (String model : VEHICLE_MODELS) {
            if (low.contains(model)) {
                out.add(model);
            }
        }
        return out;
    }

    static String firstYearRange(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        Matcher matcher = YEAR_RANGE_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1) + "-" + matcher.group(2);
        }
        return "";
    }
}
