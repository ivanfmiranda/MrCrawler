package tools.dataset.product;

import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CodesExtractor {
    private static final Set<String> AFTERMARKET_BRANDS = Set.of(
            "BOSCH", "SKF", "TRW", "NGK", "DENSO", "VALEO", "COFAP", "NAKATA", "MAHLE", "DELPHI", "TECFIL"
    );

    private static final Pattern LABELED_PATTERN = Pattern.compile(
            "(?i)\\b(ean|gtin(?:8|12|13|14)?|sku|ref(?:er(?:e|\\u00EA)ncia)?|c[o\\u00F3]d(?:igo)?|mpn|oem|pn|part\\s*number)\\s*[:#\\-]?\\s*([a-z0-9]+(?:[\\-/ ]+[a-z0-9]+){0,4}?)(?=\\s+(?:ean|gtin(?:8|12|13|14)?|sku|ref(?:er(?:e|\\u00EA)ncia)?|c[o\\u00F3]d(?:igo)?|mpn|oem|pn|part\\s*number|bosch|skf|trw|ngk|denso|valeo|cofap|nakata|mahle|delphi|tecfil)\\b|[,;.)\\]]|$)"
    );
    private static final Pattern GTIN_DIGITS_PATTERN = Pattern.compile("\\b(\\d{8}|\\d{12}|\\d{13}|\\d{14})\\b");
    private static final Pattern OEM_SPACED_PATTERN = Pattern.compile("\\b([A-Z]{1,3}\\d[A-Z0-9]{1,3}(?:[\\s\\-]\\d{2,4}){1,3})\\b");
    private static final Pattern OEM_COMPACT_PATTERN = Pattern.compile("\\b([A-Z]?\\d[A-Z0-9]{6,15})\\b");
    private static final Pattern AFTERMARKET_PATTERN = Pattern.compile(
            "(?i)\\b(BOSCH|SKF|TRW|NGK|DENSO|VALEO|COFAP|NAKATA|MAHLE|DELPHI|TECFIL)\\s+([A-Z0-9]{2,10}(?:[\\s-](?!BOSCH\\b|SKF\\b|TRW\\b|NGK\\b|DENSO\\b|VALEO\\b|COFAP\\b|NAKATA\\b|MAHLE\\b|DELPHI\\b|TECFIL\\b|EAN\\b|GTIN\\b|OEM\\b|SKU\\b|MPN\\b)[A-Z0-9]{2,10})?)\\b"
    );

    private static final Pattern PRICE_PATTERN = Pattern.compile("(?i)R\\$\\s?\\d|\\d{1,3}(?:\\.\\d{3})*,\\d{2}");
    private static final Pattern URL_PATTERN = Pattern.compile("(?i)https?://|www\\.");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?:\\+?\\d{1,3}[\\s\\-]*)?(?:\\(?\\d{2}\\)?[\\s\\-]*)?\\d{4,5}[\\s\\-]?\\d{4}");
    private static final Pattern DATE_PATTERN = Pattern.compile("(?i)\\b\\d{1,2}[/-]\\d{1,2}(?:[/-]\\d{2,4})\\b|\\b\\d{4}[/-]\\d{1,2}[/-]\\d{1,2}\\b");

    public List<ProductCode> extract(String text) {
        return extract(text, null);
    }

    public List<ProductCode> extract(String text, String fallbackBrand) {
        String source = DatasetTextHeuristics.safe(text);
        if (source.isBlank()) {
            return List.of();
        }

        LinkedHashMap<String, ProductCode> out = new LinkedHashMap<>();
        collectLabeled(source, out, fallbackBrand);
        collectAftermarket(source, out);
        collectGtins(source, out);
        collectOemPatterns(source, out, fallbackBrand);
        return List.copyOf(out.values());
    }

    private void collectLabeled(String text, LinkedHashMap<String, ProductCode> out, String fallbackBrand) {
        Matcher matcher = LABELED_PATTERN.matcher(text);
        while (matcher.find()) {
            String label = safeUpper(matcher.group(1));
            String rawValue = matcher.group(2);
            if (rawValue == null || rawValue.isBlank()) {
                continue;
            }
            String type = mapLabelType(label);
            String normalized = normalizeValue(rawValue, type);
            if (!isCandidateUseful(rawValue, normalized, type)) {
                continue;
            }
            String brand = "SKU".equals(type) ? safeUpperOrNull(fallbackBrand) : null;
            ProductCode code = new ProductCode(type, normalized, brand, confidenceForType(type, true), "labeled:" + label.toLowerCase(Locale.ROOT));
            put(out, code);
        }
    }

    private void collectAftermarket(String text, LinkedHashMap<String, ProductCode> out) {
        Matcher matcher = AFTERMARKET_PATTERN.matcher(text);
        while (matcher.find()) {
            String brand = safeUpperOrNull(matcher.group(1));
            String value = matcher.group(2);
            if (brand == null || value == null || value.isBlank()) {
                continue;
            }
            String normalized = normalizeValue(value, "MPN");
            if (!isCandidateUseful(value, normalized, "MPN")) {
                continue;
            }
            ProductCode code = new ProductCode("MANUFACTURER", normalized, brand, 0.95d, "aftermarket_pattern");
            put(out, code);
        }
    }

    private void collectGtins(String text, LinkedHashMap<String, ProductCode> out) {
        Matcher matcher = GTIN_DIGITS_PATTERN.matcher(text);
        while (matcher.find()) {
            String digits = normalizeValue(matcher.group(1), "GTIN");
            if (!isValidGtin(digits)) {
                continue;
            }
            ProductCode code = new ProductCode("GTIN", digits, null, 0.92d, "regex_gtin");
            put(out, code);
        }
    }

    private void collectOemPatterns(String text, LinkedHashMap<String, ProductCode> out, String fallbackBrand) {
        Matcher spaced = OEM_SPACED_PATTERN.matcher(text.toUpperCase(Locale.ROOT));
        while (spaced.find()) {
            if (hasAftermarketBrandPrefix(text, spaced.start(1))) {
                continue;
            }
            String raw = spaced.group(1);
            String normalized = normalizeValue(raw, "OEM");
            if (!isCandidateUseful(raw, normalized, "OEM")) {
                continue;
            }
            ProductCode code = new ProductCode("OEM", normalized, safeUpperOrNull(fallbackBrand), 0.88d, "regex_oem_spaced");
            put(out, code);
        }

        Matcher compact = OEM_COMPACT_PATTERN.matcher(text.toUpperCase(Locale.ROOT));
        while (compact.find()) {
            if (hasAftermarketBrandPrefix(text, compact.start(1))) {
                continue;
            }
            String raw = compact.group(1);
            String normalized = normalizeValue(raw, "OEM");
            if (!isCandidateUseful(raw, normalized, "OEM")) {
                continue;
            }
            ProductCode code = new ProductCode("OEM", normalized, safeUpperOrNull(fallbackBrand), 0.84d, "regex_oem_compact");
            put(out, code);
        }
    }

    private static void put(LinkedHashMap<String, ProductCode> out, ProductCode code) {
        if (code == null || code.value() == null || code.value().isBlank()) {
            return;
        }
        ProductCode existing = out.get(code.key());
        if (existing == null || code.confidence() >= existing.confidence()) {
            out.put(code.key(), code);
        }
    }

    private static String mapLabelType(String label) {
        if (label.startsWith("EAN") || label.startsWith("GTIN")) {
            return "GTIN";
        }
        if (label.startsWith("OEM")) {
            return "OEM";
        }
        if (label.startsWith("MPN") || label.startsWith("PN") || label.startsWith("PARTNUMBER")) {
            return "MPN";
        }
        if (label.startsWith("REF")) {
            return "CROSS_REF";
        }
        return "SKU";
    }

    private static double confidenceForType(String type, boolean labeled) {
        if (!labeled) {
            return 0.80d;
        }
        return switch (type) {
            case "GTIN" -> 0.98d;
            case "OEM" -> 0.94d;
            case "MPN" -> 0.93d;
            case "CROSS_REF" -> 0.86d;
            case "SKU" -> 0.82d;
            default -> 0.78d;
        };
    }

    private static String normalizeValue(String raw, String type) {
        String value = DatasetTextHeuristics.compactWhitespace(DatasetTextHeuristics.safe(raw)).toUpperCase(Locale.ROOT);
        value = value.replaceAll("(?i)^(?:EAN|GTIN(?:8|12|13|14)?|SKU|REF(?:ER(?:E|\\u00CA)NCIA)?|C[O\\u00D3]D(?:IGO)?|MPN|OEM|PN|PART\\s*NUMBER)\\s*[:#\\-]*\\s*", "");
        if ("GTIN".equals(type) || "EAN".equals(type)) {
            return value.replaceAll("[^0-9]", "");
        }
        return value.replaceAll("[^A-Z0-9]", "");
    }

    private static boolean isCandidateUseful(String rawValue, String normalizedValue, String type) {
        if (normalizedValue == null || normalizedValue.isBlank() || normalizedValue.length() < 5) {
            return false;
        }

        String raw = DatasetTextHeuristics.safe(rawValue);
        if (PRICE_PATTERN.matcher(raw).find()) {
            return false;
        }
        if (URL_PATTERN.matcher(raw).find()) {
            return false;
        }
        if (!containsLetter(raw) && PHONE_PATTERN.matcher(raw).find()) {
            return false;
        }
        if (DATE_PATTERN.matcher(raw).find()) {
            return false;
        }

        if (normalizedValue.matches("\\d{4}")) {
            int year = Integer.parseInt(normalizedValue);
            if (year >= 1900 && year <= 2099) {
                return false;
            }
        }

        if ("GTIN".equals(type) || "EAN".equals(type)) {
            return isValidGtin(normalizedValue);
        }

        if (normalizedValue.matches("\\d+")) {
            return false;
        }

        boolean hasDigit = false;
        boolean hasLetter = false;
        for (int i = 0; i < normalizedValue.length(); i++) {
            char ch = normalizedValue.charAt(i);
            if (Character.isDigit(ch)) {
                hasDigit = true;
            } else if (Character.isLetter(ch)) {
                hasLetter = true;
            }
        }
        return hasDigit && hasLetter;
    }

    private static boolean containsLetter(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLetter(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAftermarketBrandPrefix(String text, int matchStart) {
        if (text == null || text.isBlank() || matchStart <= 0) {
            return false;
        }
        int cursor = Math.max(0, matchStart - 1);
        while (cursor >= 0 && Character.isWhitespace(text.charAt(cursor))) {
            cursor--;
        }
        if (cursor < 0) {
            return false;
        }
        int end = cursor + 1;
        while (cursor >= 0) {
            char ch = text.charAt(cursor);
            if (!(Character.isLetterOrDigit(ch) || ch == '_' || ch == '-')) {
                break;
            }
            cursor--;
        }
        int start = cursor + 1;
        if (start >= end) {
            return false;
        }
        String token = text.substring(start, end).trim().toUpperCase(Locale.ROOT).replace('-', '_');
        return AFTERMARKET_BRANDS.contains(token);
    }

    public static boolean isValidGtin(String digits) {
        if (digits == null || !digits.matches("\\d{8}|\\d{12}|\\d{13}|\\d{14}")) {
            return false;
        }
        int checkDigit = digits.charAt(digits.length() - 1) - '0';
        int sum = 0;
        int positionFromRight = 1;
        for (int i = digits.length() - 2; i >= 0; i--, positionFromRight++) {
            int digit = digits.charAt(i) - '0';
            int multiplier = (positionFromRight % 2 == 1) ? 3 : 1;
            sum += digit * multiplier;
        }
        int expected = (10 - (sum % 10)) % 10;
        return expected == checkDigit;
    }

    private static String safeUpper(String value) {
        return DatasetTextHeuristics.safe(value).trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    private static String safeUpperOrNull(String value) {
        String normalized = safeUpper(value);
        return normalized.isBlank() ? null : normalized;
    }
}
