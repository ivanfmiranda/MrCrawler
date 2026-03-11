package tools.dataset.signals;

import com.fasterxml.jackson.databind.JsonNode;
import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PartCodesNormalizer {
    private static final String LABEL_TOKEN = "(?:ean|gtin|oem|oe|pn|p/n|part\\s*number|ref(?:er(?:e|\\u00EA)ncia)?|cross\\s*ref|sku|cod(?:igo)?|c[o\\u00F3]digo|mpn)";
    private static final String BRAND_TOKEN = "(?:bosch|skf|trw|ngk|denso|tecfil|cofap|nakata|mahle|delphi|valeo|magneti\\s*marelli)";
    private static final Pattern LABEL_PATTERN = Pattern.compile(
            "(?i)\\b(" + LABEL_TOKEN + ")\\s*[:#\\-]?\\s*([a-z0-9]+(?:[\\-/ ]+[a-z0-9]+){0,4}?)(?=\\s+" + LABEL_TOKEN + "\\b|\\s+" + BRAND_TOKEN + "\\b|[,;.)\\]]|$)"
    );
    private static final Pattern EAN_PATTERN = Pattern.compile("(?i)\\b(?:ean|gtin(?:8|12|13|14)?)\\s*[:#\\-]?\\s*(\\d{8,14})\\b");
    private static final Pattern AFTERMARKET_PATTERN = Pattern.compile(
            "(?i)\\b(" + BRAND_TOKEN + ")\\s+([a-z0-9]{2,10}(?:[\\s-](?=[a-z0-9]*\\d)[a-z0-9]{2,10})?)(?=\\s+" + LABEL_TOKEN + "\\b|\\s+" + BRAND_TOKEN + "\\b|[,;.)\\]]|$)"
    );
    private static final Pattern META_CONTENT_PATTERN = Pattern.compile(
            "(?is)(?:itemprop|name)\\s*=\\s*['\\\"](gtin(?:8|12|13|14)?|ean|mpn|oem|sku|partnumber|part-number|codigo|ref)['\\\"][^>]*\\bcontent\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"]"
    );
    private static final Pattern DATA_ATTR_PATTERN = Pattern.compile(
            "(?i)\\bdata-(gtin(?:8|12|13|14)?|ean|mpn|oem|sku|partnumber|part-number|codigo|ref)\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"]"
    );

    private static final Pattern URL_PATTERN = Pattern.compile("(?i)https?://|www\\.");
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?i)r\\$\\s?\\d|\\d{1,3}(?:\\.\\d{3})*,\\d{2}");
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "(?i)\\b\\d{1,2}[/-]\\d{1,2}(?:[/-]\\d{2,4})\\b|\\b\\d{4}[/-]\\d{1,2}[/-]\\d{1,2}\\b"
    );
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?i)(?:\\+?\\d{1,3}[\\s-]*)?(?:\\(?\\d{2}\\)?[\\s-]*)?\\d{4,5}[\\s-]?\\d{4}"
    );
    private static final Pattern DIGITS_ONLY_PATTERN = Pattern.compile("^\\d+$");

    private static final Set<String> KNOWN_BRANDS = Set.of(
            "BOSCH", "SKF", "TRW", "NGK", "DENSO", "TECFIL", "COFAP", "NAKATA", "MAHLE", "DELPHI", "VALEO", "MAGNETI_MARELLI"
    );
    private static final String STRATEGY_REGEX_TEXT = "regex_text";
    private static final String STRATEGY_JSONLD = "jsonld";
    private static final String STRATEGY_SPEC_TABLE = "spec_table";
    private static final String STRATEGY_META_TAGS = "meta_tags";

    private final PartNumberExtractor partNumberExtractor;

    public PartCodesNormalizer() {
        this(new PartNumberExtractor());
    }

    public PartCodesNormalizer(PartNumberExtractor partNumberExtractor) {
        this.partNumberExtractor = partNumberExtractor == null ? new PartNumberExtractor() : partNumberExtractor;
    }

    public List<PartCode> normalize(String text) {
        return extractWithEvidence(text).codes();
    }

    public CodesExtractionResult extractWithEvidence(String text) {
        String source = DatasetTextHeuristics.safe(text);
        if (source.isBlank()) {
            return CodesExtractionResult.empty();
        }
        String textSource = detectTextSource(source);

        List<Candidate> collected = new ArrayList<>();
        collectLabeled(source, textSource, collected);
        collectAftermarket(source, textSource, collected);
        collectMetaTags(source, collected);
        collectJsonLd(source, collected);
        collectInferred(source, textSource, collected);

        collected.sort(
                Comparator.comparingInt(Candidate::start)
                        .thenComparingInt(Candidate::priority)
                        .thenComparing((left, right) -> Integer.compare(
                                DatasetTextHeuristics.safe(right.rawValue()).length(),
                                DatasetTextHeuristics.safe(left.rawValue()).length()
                        ))
        );

        LinkedHashMap<String, PartCode> uniqueCodes = new LinkedHashMap<>();
        LinkedHashMap<String, CodeCandidate> uniqueCandidates = new LinkedHashMap<>();
        LinkedHashSet<String> seenValueBrand = new LinkedHashSet<>();
        LinkedHashMap<String, Integer> strategyHits = new LinkedHashMap<>();

        for (Candidate candidate : collected) {
            if (candidate == null) {
                continue;
            }
            String normalizedValue = normalizeValue(candidate.rawValue(), candidate.type());
            if (!isUseful(candidate.rawValue(), normalizedValue, candidate.type())) {
                continue;
            }
            String normalizedBrand = normalizeBrand(candidate.brand());
            if (candidate.type() == PartCodeType.MANUFACTURER && (normalizedBrand == null || normalizedBrand.isBlank())) {
                continue;
            }

            String valueBrandKey = normalizedValue + "|" + safeUpper(normalizedBrand);
            if ("inferred_part_number".equals(candidate.provenance()) && seenValueBrand.contains(valueBrandKey)) {
                continue;
            }

            PartCode code = new PartCode(
                    candidate.type().name(),
                    normalizedValue,
                    normalizedBrand,
                    round3(candidate.confidence()),
                    candidate.provenance()
            );
            String codeKey = codeKey(code);
            if (uniqueCodes.putIfAbsent(codeKey, code) == null) {
                seenValueBrand.add(valueBrandKey);
                strategyHits.merge(candidate.strategy(), 1, Integer::sum);
                CodeCandidate evidence = new CodeCandidate(
                        DatasetTextHeuristics.compactWhitespace(candidate.rawValue()),
                        normalizedValue,
                        code.type(),
                        candidate.strategy(),
                        candidate.source(),
                        code.confidence(),
                        code.provenance()
                );
                uniqueCandidates.put(codeKey, evidence);
            }
        }

        return new CodesExtractionResult(
                List.copyOf(uniqueCodes.values()),
                List.copyOf(uniqueCandidates.values()),
                Map.copyOf(strategyHits)
        );
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("labelsPattern", LABEL_PATTERN.pattern());
        out.put("aftermarketPattern", AFTERMARKET_PATTERN.pattern());
        out.put("eanPattern", EAN_PATTERN.pattern());
        out.put("jsonld", "gtin/ean/mpn/oem/sku/additionalProperty");
        out.put("metaTags", "itemprop,name,data-*");
        out.put("types", List.of("OEM", "MANUFACTURER", "EAN", "SKU_SELLER", "CROSS_REF"));
        out.put("strategies", List.of(STRATEGY_REGEX_TEXT, STRATEGY_JSONLD, STRATEGY_SPEC_TABLE, STRATEGY_META_TAGS));
        out.put("guards", List.of(
                "ignore_prices",
                "ignore_phones",
                "ignore_dates",
                "ignore_urls",
                "ignore_pure_years",
                "ignore_short_tokens"
        ));
        out.put("normalization", "uppercase_strip_label_collapse_separators");
        return out;
    }

    public static boolean isUsefulCode(PartCode code) {
        if (code == null || code.value() == null || code.value().isBlank()) {
            return false;
        }
        String type = safeUpper(code.type());
        String value = safeUpper(code.value()).replaceAll("[^A-Z0-9]", "");
        if (value.length() < 5) {
            return false;
        }
        boolean hasDigit = false;
        boolean hasLetter = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isDigit(ch)) {
                hasDigit = true;
            } else if (Character.isLetter(ch)) {
                hasLetter = true;
            }
        }

        if ("EAN".equals(type)) {
            String digits = value.replaceAll("[^0-9]", "");
            return isValidGtin(digits);
        }
        if ("MANUFACTURER".equals(type)) {
            return hasDigit && hasLetter && code.brand() != null && !code.brand().isBlank();
        }
        if ("OEM".equals(type) || "CROSS_REF".equals(type)) {
            return hasDigit && hasLetter;
        }
        return false;
    }

    private void collectLabeled(String text, String textSource, List<Candidate> out) {
        Matcher labeled = LABEL_PATTERN.matcher(text);
        while (labeled.find()) {
            String label = safeUpper(labeled.group(1));
            String rawValue = labeled.group(2);
            if (rawValue == null || rawValue.isBlank()) {
                continue;
            }
            PartCodeType type = mapLabelToType(label);
            double confidence = switch (type) {
                case EAN -> 0.97d;
                case OEM -> 0.95d;
                case CROSS_REF -> 0.87d;
                case SKU_SELLER -> 0.80d;
                case MANUFACTURER -> 0.90d;
            };
            out.add(new Candidate(
                    labeled.start(2),
                    1,
                    type,
                    rawValue,
                    null,
                    confidence,
                    "labeled:" + normalizeLabel(label),
                    STRATEGY_SPEC_TABLE,
                    textSource
            ));
        }

        Matcher ean = EAN_PATTERN.matcher(text);
        while (ean.find()) {
            String rawValue = ean.group(1);
            if (rawValue == null || rawValue.isBlank()) {
                continue;
            }
            out.add(new Candidate(
                    ean.start(1),
                    0,
                    PartCodeType.EAN,
                    rawValue,
                    null,
                    0.98d,
                    "labeled:ean",
                    STRATEGY_SPEC_TABLE,
                    textSource
            ));
        }
    }

    private void collectAftermarket(String text, String textSource, List<Candidate> out) {
        Matcher matcher = AFTERMARKET_PATTERN.matcher(text);
        while (matcher.find()) {
            String brand = normalizeBrandToken(matcher.group(1));
            String value = matcher.group(2);
            if (brand == null || value == null || value.isBlank()) {
                continue;
            }
            out.add(new Candidate(
                    matcher.start(),
                    2,
                    PartCodeType.MANUFACTURER,
                    value,
                    brand,
                    0.95d,
                    "aftermarket_pattern",
                    STRATEGY_REGEX_TEXT,
                    textSource
            ));
        }
    }

    private void collectMetaTags(String text, List<Candidate> out) {
        Matcher itemprop = META_CONTENT_PATTERN.matcher(text);
        while (itemprop.find()) {
            String label = itemprop.group(1);
            String value = itemprop.group(2);
            if (value == null || value.isBlank()) {
                continue;
            }
            PartCodeType type = mapLabelToType(label);
            out.add(new Candidate(
                    itemprop.start(2),
                    1,
                    type,
                    value,
                    null,
                    0.90d,
                    "meta:" + normalizeLabel(label),
                    STRATEGY_META_TAGS,
                    "html-main"
            ));
        }

        Matcher dataAttr = DATA_ATTR_PATTERN.matcher(text);
        while (dataAttr.find()) {
            String label = dataAttr.group(1);
            String value = dataAttr.group(2);
            if (value == null || value.isBlank()) {
                continue;
            }
            PartCodeType type = mapLabelToType(label);
            out.add(new Candidate(
                    dataAttr.start(2),
                    1,
                    type,
                    value,
                    null,
                    0.88d,
                    "meta:data-" + normalizeLabel(label),
                    STRATEGY_META_TAGS,
                    "html-main"
            ));
        }
    }

    private void collectJsonLd(String text, List<Candidate> out) {
        List<JsonNode> nodes = JsonLdSignalsParser.productLikeNodes(JsonLdSignalsParser.parse(text));
        int order = 0;
        for (JsonNode node : nodes) {
            if (node == null || !node.isObject()) {
                continue;
            }
            String brand = normalizeBrandToken(JsonLdSignalsParser.normalizeBrandFromJsonLd(node));
            order = collectJsonLdKeys(node, brand, order, out, "");

            JsonNode offers = node.get("offers");
            if (offers != null) {
                if (offers.isArray()) {
                    for (JsonNode offer : offers) {
                        order = collectJsonLdKeys(offer, brand, order, out, "offers.");
                    }
                } else {
                    order = collectJsonLdKeys(offers, brand, order, out, "offers.");
                }
            }

            for (JsonLdSignalsParser.PropertyValue property : JsonLdSignalsParser.additionalProperties(node)) {
                if (property == null) {
                    continue;
                }
                PartCodeType type = mapLabelToType(property.name());
                out.add(new Candidate(
                        50_000 + order++,
                        0,
                        type,
                        property.value(),
                        brand,
                        0.90d,
                        "jsonld:additionalProperty." + normalizeLabel(property.name()),
                        STRATEGY_JSONLD,
                        "jsonld"
                ));
            }
        }
    }

    private int collectJsonLdKeys(
            JsonNode node,
            String brand,
            int order,
            List<Candidate> out,
            String pathPrefix
    ) {
        if (node == null || !node.isObject()) {
            return order;
        }
        order = addJsonLdCandidate(node, brand, order, out, pathPrefix, PartCodeType.EAN, 0.98d,
                "gtin", "gtin8", "gtin12", "gtin13", "gtin14", "ean");
        order = addJsonLdCandidate(node, brand, order, out, pathPrefix, PartCodeType.OEM, 0.93d,
                "mpn", "oem", "partNumber", "partnumber", "productID", "productId", "pn");
        order = addJsonLdCandidate(node, brand, order, out, pathPrefix, PartCodeType.SKU_SELLER, 0.86d,
                "sku");
        return order;
    }

    private int addJsonLdCandidate(
            JsonNode node,
            String brand,
            int order,
            List<Candidate> out,
            String pathPrefix,
            PartCodeType type,
            double confidence,
            String... keys
    ) {
        for (String key : keys) {
            String value = JsonLdSignalsParser.textValue(node, key);
            if (value == null || value.isBlank()) {
                continue;
            }
            out.add(new Candidate(
                    40_000 + order++,
                    0,
                    type,
                    value,
                    brand,
                    confidence,
                    "jsonld:" + pathPrefix + key,
                    STRATEGY_JSONLD,
                    "jsonld"
            ));
        }
        return order;
    }

    private void collectInferred(String text, String textSource, List<Candidate> out) {
        List<String> inferred = partNumberExtractor.extract(text);
        int index = 0;
        for (String value : inferred) {
            if (value == null || value.isBlank()) {
                continue;
            }
            String upper = value.trim().toUpperCase(Locale.ROOT);
            String brand = null;
            String code = upper;
            PartCodeType type = PartCodeType.OEM;
            double confidence = 0.84d;

            int space = upper.indexOf(' ');
            if (space > 0) {
                String maybeBrand = normalizeBrandToken(upper.substring(0, space));
                String remainder = upper.substring(space + 1).trim();
                if (maybeBrand != null && !remainder.isBlank()) {
                    brand = maybeBrand;
                    code = remainder;
                    type = PartCodeType.MANUFACTURER;
                    confidence = 0.90d;
                }
            } else if (DIGITS_ONLY_PATTERN.matcher(upper).matches() && upper.length() >= 8 && upper.length() <= 14) {
                type = PartCodeType.EAN;
                confidence = 0.74d;
            }

            out.add(new Candidate(
                    100_000 + index++,
                    5,
                    type,
                    code,
                    brand,
                    confidence,
                    "inferred_part_number",
                    STRATEGY_REGEX_TEXT,
                    textSource
            ));
        }
    }

    private static String normalizeValue(String rawValue, PartCodeType type) {
        String value = DatasetTextHeuristics.compactWhitespace(rawValue).toUpperCase(Locale.ROOT);
        value = value.replaceAll("(?i)^(?:EAN|GTIN|OEM|OE|PN|P/N|MPN|PART\\s*NUMBER|SKU|REF(?:ER(?:E|\\u00CA)NCIA)?|CROSS\\s*REF|COD(?:IGO)?|C[O\\u00D3]DIGO)\\s*[:#\\-]*\\s*", "");
        if (value.isBlank()) {
            return "";
        }
        if (type == PartCodeType.EAN) {
            return value.replaceAll("[^0-9]", "");
        }
        return value.replaceAll("[^A-Z0-9]", "");
    }

    private static boolean isUseful(String raw, String normalized, PartCodeType type) {
        if (normalized == null || normalized.isBlank() || normalized.length() < 5) {
            return false;
        }
        String rawText = DatasetTextHeuristics.safe(raw).toUpperCase(Locale.ROOT);
        if (URL_PATTERN.matcher(rawText).find() || URL_PATTERN.matcher(normalized).find()) {
            return false;
        }
        if (PRICE_PATTERN.matcher(rawText).find()) {
            return false;
        }
        if (DATE_PATTERN.matcher(rawText).find()) {
            return false;
        }
        if (type != PartCodeType.EAN
                && !containsLetter(rawText)
                && PHONE_PATTERN.matcher(rawText).find()) {
            return false;
        }

        if (DIGITS_ONLY_PATTERN.matcher(normalized).matches()) {
            if (normalized.length() == 4) {
                int year = Integer.parseInt(normalized);
                if (year >= 1900 && year <= 2099) {
                    return false;
                }
            }
            if (type == PartCodeType.EAN) {
                return isValidGtin(normalized);
            }
            return normalized.length() >= 8;
        }

        boolean hasDigit = false;
        boolean hasLetter = false;
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (Character.isDigit(ch)) {
                hasDigit = true;
            } else if (Character.isLetter(ch)) {
                hasLetter = true;
            }
        }
        if (type == PartCodeType.EAN) {
            String digits = normalized.replaceAll("[^0-9]", "");
            return isValidGtin(digits);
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

    private static boolean isValidGtin(String digits) {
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
        int computed = (10 - (sum % 10)) % 10;
        return computed == checkDigit;
    }

    private static PartCodeType mapLabelToType(String label) {
        String value = normalizeLabel(label);
        if (value.startsWith("EAN") || value.startsWith("GTIN")) {
            return PartCodeType.EAN;
        }
        if (value.startsWith("OEM") || value.startsWith("OE") || value.startsWith("PN") || value.startsWith("P/N")
                || value.startsWith("MPN") || value.startsWith("PARTNUMBER")) {
            return PartCodeType.OEM;
        }
        if (value.startsWith("REF") || value.startsWith("CROSSREF")) {
            return PartCodeType.CROSS_REF;
        }
        return PartCodeType.SKU_SELLER;
    }

    private static String normalizeLabel(String label) {
        return safeUpper(label).replaceAll("[^A-Z0-9]", "");
    }

    private static String normalizeBrand(String brand) {
        if (brand == null || brand.isBlank()) {
            return null;
        }
        String normalized = normalizeBrandToken(brand);
        return normalized == null || normalized.isBlank() ? null : normalized;
    }

    private static String normalizeBrandToken(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = DatasetTextHeuristics.compactWhitespace(value)
                .toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        if (normalized.isBlank()) {
            return null;
        }
        if ("MAGNETI".equals(normalized)) {
            return "MAGNETI_MARELLI";
        }
        if ("MAGNETI_MARELLI".equals(normalized)) {
            return normalized;
        }
        if (KNOWN_BRANDS.contains(normalized)) {
            return normalized;
        }
        return null;
    }

    private static String detectTextSource(String text) {
        String value = DatasetTextHeuristics.safe(text);
        if (value.contains("<") && value.contains(">")) {
            return "html-main";
        }
        return "plain-text";
    }

    private static String codeKey(PartCode code) {
        return safeUpper(code.type()) + "|" + safeUpper(code.value()) + "|" + safeUpper(code.brand());
    }

    private static double round3(double value) {
        return Math.round(Math.max(0d, Math.min(1d, value)) * 1_000d) / 1_000d;
    }

    private static String safeUpper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    public enum PartCodeType {
        OEM,
        MANUFACTURER,
        EAN,
        SKU_SELLER,
        CROSS_REF
    }

    public record PartCode(
            String type,
            String value,
            String brand,
            double confidence,
            String provenance
    ) {
    }

    public record CodeCandidate(
            String rawCandidate,
            String normalizedValue,
            String type,
            String strategy,
            String source,
            double confidence,
            String provenance
    ) {
    }

    public record CodesExtractionResult(
            List<PartCode> codes,
            List<CodeCandidate> candidates,
            Map<String, Integer> strategyHits
    ) {
        public static CodesExtractionResult empty() {
            return new CodesExtractionResult(List.of(), List.of(), Map.of());
        }
    }

    private record Candidate(
            int start,
            int priority,
            PartCodeType type,
            String rawValue,
            String brand,
            double confidence,
            String provenance,
            String strategy,
            String source
    ) {
    }
}
