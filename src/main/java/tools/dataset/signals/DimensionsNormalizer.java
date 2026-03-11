package tools.dataset.signals;

import com.fasterxml.jackson.databind.JsonNode;
import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DimensionsNormalizer {
    private static final Pattern TRIPLET_PATTERN = Pattern.compile(
            "(?i)(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m|pol|\"|in|inch|inches)?\\s*[x\\u00D7]\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m|pol|\"|in|inch|inches)?\\s*[x\\u00D7]\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m|pol|\"|in|inch|inches)?"
    );
    private static final Pattern LENGTH_PATTERN = Pattern.compile(
            "(?i)\\b(?:comprimento|length|profundidade|depth|c[:\\s])\\s*[:=\\-]?\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m|pol|\"|in|inch|inches)\\b"
    );
    private static final Pattern WIDTH_PATTERN = Pattern.compile(
            "(?i)\\b(?:largura|width|l[:\\s])\\s*[:=\\-]?\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m|pol|\"|in|inch|inches)\\b"
    );
    private static final Pattern HEIGHT_PATTERN = Pattern.compile(
            "(?i)\\b(?:altura|height|a[:\\s])\\s*[:=\\-]?\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m|pol|\"|in|inch|inches)\\b"
    );
    private static final Pattern WEIGHT_PATTERN = Pattern.compile(
            "(?i)\\b(?:peso(?:\\s*(?:bruto|liquido|l[i\\u00ED]quido))?|weight)\\s*[:=\\-]?\\s*(\\d{1,5}(?:[\\.,]\\d{1,3})?)\\s*(kg|g|gramas?|grams?)\\b"
    );
    private static final Pattern META_DIM_PATTERN = Pattern.compile(
            "(?is)(?:itemprop|name)\\s*=\\s*['\\\"](height|width|depth|length|weight)['\\\"][^>]*\\bcontent\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"]"
    );
    private static final Pattern DATA_DIM_PATTERN = Pattern.compile(
            "(?i)\\bdata-(height|width|depth|length|weight)\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"]"
    );

    private static final List<String> ESTIMATE_HINTS = List.of("aprox", "aproximad", "estimad", "estimativa");
    private static final List<String> SPEC_HINTS = List.of("especifica", "ficha tecnica", "medidas", "dimens", "caracteristicas", "especificacoes");
    private static final List<String> MANUAL_HINTS = List.of("manual", "catalogo tecnico");

    private static final String STRATEGY_REGEX_TEXT = "regex_text";
    private static final String STRATEGY_JSONLD = "jsonld";
    private static final String STRATEGY_SPEC_TABLE = "spec_table";
    private static final String STRATEGY_META_TAGS = "meta_tags";

    public Dimensions normalize(String text) {
        return extractWithEvidence(text).dimensions();
    }

    public DimensionsExtractionResult extractWithEvidence(String text) {
        String source = DatasetTextHeuristics.safe(text);
        if (source.isBlank()) {
            return DimensionsExtractionResult.empty();
        }
        String normalized = DatasetTextHeuristics.normalizeForSearch(source);
        String textSource = detectTextSource(source);

        ValueHolder holder = new ValueHolder();
        List<DimensionCandidate> candidates = new ArrayList<>();
        Map<String, Integer> strategyHits = new LinkedHashMap<>();

        boolean fromJsonLd = collectFromJsonLd(source, holder, candidates, strategyHits);
        boolean fromSpecTable = collectFromSpecTable(source, holder, candidates, strategyHits, textSource);
        boolean fromMeta = collectFromMetaTags(source, holder, candidates, strategyHits);
        collectFromRegex(source, holder, candidates, strategyHits, textSource);

        String packageType = detectPackageType(normalized);
        String sourceTag = detectSourceTag(normalized);
        if (fromJsonLd) {
            sourceTag = "jsonld";
        } else if (fromSpecTable) {
            sourceTag = "spec_table";
        } else if (fromMeta) {
            sourceTag = "meta_tags";
        }

        boolean hasAny = holder.lengthMm != null || holder.widthMm != null || holder.heightMm != null || holder.weightG != null;
        if (!hasAny && packageType == null) {
            return new DimensionsExtractionResult(Dimensions.empty(), List.of(), Map.copyOf(strategyHits));
        }

        double confidence = confidence(holder, sourceTag);
        Dimensions dimensions = new Dimensions(
                holder.lengthMm,
                holder.widthMm,
                holder.heightMm,
                holder.weightG,
                packageType,
                sourceTag,
                round3(confidence)
        );

        return new DimensionsExtractionResult(
                dimensions,
                List.copyOf(candidates),
                Map.copyOf(strategyHits)
        );
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("tripletPattern", TRIPLET_PATTERN.pattern());
        map.put("weightPattern", WEIGHT_PATTERN.pattern());
        map.put("lengthPattern", LENGTH_PATTERN.pattern());
        map.put("widthPattern", WIDTH_PATTERN.pattern());
        map.put("heightPattern", HEIGHT_PATTERN.pattern());
        map.put("strategies", List.of(STRATEGY_REGEX_TEXT, STRATEGY_JSONLD, STRATEGY_SPEC_TABLE, STRATEGY_META_TAGS));
        map.put("units", List.of("mm", "cm", "m", "in/pol", "g", "kg"));
        map.put("normalization", "to_mm_and_g");
        return map;
    }

    private static boolean collectFromJsonLd(
            String text,
            ValueHolder holder,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits
    ) {
        boolean matched = false;
        List<JsonNode> nodes = JsonLdSignalsParser.productLikeNodes(JsonLdSignalsParser.parse(text));
        for (JsonNode node : nodes) {
            if (node == null || !node.isObject()) {
                continue;
            }
            matched |= applyJsonLdField(holder, candidates, strategyHits, node, "height", "heightMm", STRATEGY_JSONLD, "jsonld");
            matched |= applyJsonLdField(holder, candidates, strategyHits, node, "width", "widthMm", STRATEGY_JSONLD, "jsonld");
            matched |= applyJsonLdField(holder, candidates, strategyHits, node, "depth", "lengthMm", STRATEGY_JSONLD, "jsonld");
            matched |= applyJsonLdWeight(holder, candidates, strategyHits, node, "weight", STRATEGY_JSONLD, "jsonld");

            for (JsonLdSignalsParser.PropertyValue property : JsonLdSignalsParser.additionalProperties(node)) {
                if (property == null) {
                    continue;
                }
                String name = DatasetTextHeuristics.normalizeForSearch(property.name());
                if (name.contains("altura") || name.contains("height")) {
                    Integer mm = parseDimensionValue(property.value());
                    matched |= setHeight(holder, mm, 0.95d, "jsonld:additionalProperty.height", candidates, strategyHits, STRATEGY_JSONLD, "jsonld");
                } else if (name.contains("largura") || name.contains("width")) {
                    Integer mm = parseDimensionValue(property.value());
                    matched |= setWidth(holder, mm, 0.95d, "jsonld:additionalProperty.width", candidates, strategyHits, STRATEGY_JSONLD, "jsonld");
                } else if (name.contains("comprimento") || name.contains("depth") || name.contains("profundidade")) {
                    Integer mm = parseDimensionValue(property.value());
                    matched |= setLength(holder, mm, 0.95d, "jsonld:additionalProperty.depth", candidates, strategyHits, STRATEGY_JSONLD, "jsonld");
                } else if (name.contains("peso") || name.contains("weight")) {
                    Integer g = parseWeightValue(property.value());
                    matched |= setWeight(holder, g, 0.95d, "jsonld:additionalProperty.weight", candidates, strategyHits, STRATEGY_JSONLD, "jsonld");
                }
            }
        }
        return matched;
    }

    private static boolean collectFromSpecTable(
            String text,
            ValueHolder holder,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            String textSource
    ) {
        boolean matched = false;
        String normalized = DatasetTextHeuristics.normalizeForSearch(text);
        boolean specContext = DatasetTextHeuristics.containsAny(normalized, SPEC_HINTS);

        Matcher triplet = TRIPLET_PATTERN.matcher(text);
        while (triplet.find()) {
            String unit1 = unitOrNull(triplet.group(2));
            String unit2 = unitOrNull(triplet.group(4));
            String unit3 = unitOrNull(triplet.group(6));
            String fallbackUnit = firstNonBlank(unit1, unit2, unit3);
            if (fallbackUnit == null) {
                continue;
            }
            Integer l = toMillimeters(triplet.group(1), firstNonBlank(unit1, fallbackUnit));
            Integer w = toMillimeters(triplet.group(3), firstNonBlank(unit2, fallbackUnit));
            Integer h = toMillimeters(triplet.group(5), firstNonBlank(unit3, fallbackUnit));
            if (!isValidDimension(l) || !isValidDimension(w) || !isValidDimension(h)) {
                continue;
            }
            String raw = triplet.group();
            String strategy = specContext ? STRATEGY_SPEC_TABLE : STRATEGY_REGEX_TEXT;
            double score = specContext ? 0.92d : 0.80d;
            matched |= setLength(holder, l, score, raw, candidates, strategyHits, strategy, textSource);
            matched |= setWidth(holder, w, score, raw, candidates, strategyHits, strategy, textSource);
            matched |= setHeight(holder, h, score, raw, candidates, strategyHits, strategy, textSource);
            break;
        }

        Integer length = firstDimension(LENGTH_PATTERN, text);
        Integer width = firstDimension(WIDTH_PATTERN, text);
        Integer height = firstDimension(HEIGHT_PATTERN, text);
        if (length != null) {
            matched |= setLength(holder, length, 0.91d, "length_label", candidates, strategyHits, STRATEGY_SPEC_TABLE, textSource);
        }
        if (width != null) {
            matched |= setWidth(holder, width, 0.91d, "width_label", candidates, strategyHits, STRATEGY_SPEC_TABLE, textSource);
        }
        if (height != null) {
            matched |= setHeight(holder, height, 0.91d, "height_label", candidates, strategyHits, STRATEGY_SPEC_TABLE, textSource);
        }

        Matcher weight = WEIGHT_PATTERN.matcher(text);
        while (weight.find()) {
            Integer parsed = toGrams(weight.group(1), weight.group(2));
            if (isValidWeight(parsed)) {
                matched |= setWeight(holder, parsed, 0.91d, weight.group(), candidates, strategyHits, STRATEGY_SPEC_TABLE, textSource);
                break;
            }
        }
        return matched;
    }

    private static boolean collectFromMetaTags(
            String text,
            ValueHolder holder,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits
    ) {
        boolean matched = false;
        Matcher meta = META_DIM_PATTERN.matcher(text);
        while (meta.find()) {
            String key = DatasetTextHeuristics.normalizeForSearch(meta.group(1));
            String rawValue = meta.group(2);
            if (rawValue == null || rawValue.isBlank()) {
                continue;
            }
            if (key.contains("weight")) {
                matched |= setWeight(holder, parseWeightValue(rawValue), 0.88d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            } else if (key.contains("width")) {
                matched |= setWidth(holder, parseDimensionValue(rawValue), 0.88d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            } else if (key.contains("height")) {
                matched |= setHeight(holder, parseDimensionValue(rawValue), 0.88d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            } else if (key.contains("depth") || key.contains("length")) {
                matched |= setLength(holder, parseDimensionValue(rawValue), 0.88d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            }
        }

        Matcher dataAttr = DATA_DIM_PATTERN.matcher(text);
        while (dataAttr.find()) {
            String key = DatasetTextHeuristics.normalizeForSearch(dataAttr.group(1));
            String rawValue = dataAttr.group(2);
            if (rawValue == null || rawValue.isBlank()) {
                continue;
            }
            if (key.contains("weight")) {
                matched |= setWeight(holder, parseWeightValue(rawValue), 0.86d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            } else if (key.contains("width")) {
                matched |= setWidth(holder, parseDimensionValue(rawValue), 0.86d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            } else if (key.contains("height")) {
                matched |= setHeight(holder, parseDimensionValue(rawValue), 0.86d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            } else if (key.contains("depth") || key.contains("length")) {
                matched |= setLength(holder, parseDimensionValue(rawValue), 0.86d, rawValue, candidates, strategyHits, STRATEGY_META_TAGS, "html-main");
            }
        }
        return matched;
    }

    private static void collectFromRegex(
            String text,
            ValueHolder holder,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            String textSource
    ) {
        if (holder.lengthMm == null || holder.widthMm == null || holder.heightMm == null) {
            Matcher triplet = TRIPLET_PATTERN.matcher(text);
            while (triplet.find()) {
                String unit1 = unitOrNull(triplet.group(2));
                String unit2 = unitOrNull(triplet.group(4));
                String unit3 = unitOrNull(triplet.group(6));
                String fallbackUnit = firstNonBlank(unit1, unit2, unit3);
                if (fallbackUnit == null) {
                    continue;
                }
                Integer l = toMillimeters(triplet.group(1), firstNonBlank(unit1, fallbackUnit));
                Integer w = toMillimeters(triplet.group(3), firstNonBlank(unit2, fallbackUnit));
                Integer h = toMillimeters(triplet.group(5), firstNonBlank(unit3, fallbackUnit));
                if (!isValidDimension(l) || !isValidDimension(w) || !isValidDimension(h)) {
                    continue;
                }
                setLength(holder, l, 0.78d, triplet.group(), candidates, strategyHits, STRATEGY_REGEX_TEXT, textSource);
                setWidth(holder, w, 0.78d, triplet.group(), candidates, strategyHits, STRATEGY_REGEX_TEXT, textSource);
                setHeight(holder, h, 0.78d, triplet.group(), candidates, strategyHits, STRATEGY_REGEX_TEXT, textSource);
                break;
            }
        }
        if (holder.weightG == null) {
            Matcher weight = WEIGHT_PATTERN.matcher(text);
            while (weight.find()) {
                Integer parsed = toGrams(weight.group(1), weight.group(2));
                if (isValidWeight(parsed)) {
                    setWeight(holder, parsed, 0.75d, weight.group(), candidates, strategyHits, STRATEGY_REGEX_TEXT, textSource);
                    break;
                }
            }
        }
    }

    private static boolean applyJsonLdField(
            ValueHolder holder,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            JsonNode node,
            String key,
            String fieldName,
            String strategy,
            String source
    ) {
        String value = JsonLdSignalsParser.textValue(node, key);
        if (value == null || value.isBlank()) {
            return false;
        }
        Integer mm = parseDimensionValue(value);
        if (!isValidDimension(mm)) {
            return false;
        }
        return switch (fieldName) {
            case "lengthMm" -> setLength(holder, mm, 0.96d, value, candidates, strategyHits, strategy, source);
            case "widthMm" -> setWidth(holder, mm, 0.96d, value, candidates, strategyHits, strategy, source);
            case "heightMm" -> setHeight(holder, mm, 0.96d, value, candidates, strategyHits, strategy, source);
            default -> false;
        };
    }

    private static boolean applyJsonLdWeight(
            ValueHolder holder,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            JsonNode node,
            String key,
            String strategy,
            String source
    ) {
        String value = JsonLdSignalsParser.textValue(node, key);
        if (value == null || value.isBlank()) {
            return false;
        }
        Integer grams = parseWeightValue(value);
        if (!isValidWeight(grams)) {
            return false;
        }
        return setWeight(holder, grams, 0.96d, value, candidates, strategyHits, strategy, source);
    }

    private static boolean setLength(
            ValueHolder holder,
            Integer value,
            double score,
            String raw,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            String strategy,
            String source
    ) {
        if (!isValidDimension(value)) {
            return false;
        }
        if (holder.lengthMm == null || score >= holder.lengthScore) {
            holder.lengthMm = value;
            holder.lengthScore = score;
        }
        registerCandidate(candidates, strategyHits, new DimensionCandidate(raw, value + "mm", "lengthMm", strategy, source, round3(score)));
        return true;
    }

    private static boolean setWidth(
            ValueHolder holder,
            Integer value,
            double score,
            String raw,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            String strategy,
            String source
    ) {
        if (!isValidDimension(value)) {
            return false;
        }
        if (holder.widthMm == null || score >= holder.widthScore) {
            holder.widthMm = value;
            holder.widthScore = score;
        }
        registerCandidate(candidates, strategyHits, new DimensionCandidate(raw, value + "mm", "widthMm", strategy, source, round3(score)));
        return true;
    }

    private static boolean setHeight(
            ValueHolder holder,
            Integer value,
            double score,
            String raw,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            String strategy,
            String source
    ) {
        if (!isValidDimension(value)) {
            return false;
        }
        if (holder.heightMm == null || score >= holder.heightScore) {
            holder.heightMm = value;
            holder.heightScore = score;
        }
        registerCandidate(candidates, strategyHits, new DimensionCandidate(raw, value + "mm", "heightMm", strategy, source, round3(score)));
        return true;
    }

    private static boolean setWeight(
            ValueHolder holder,
            Integer value,
            double score,
            String raw,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            String strategy,
            String source
    ) {
        if (!isValidWeight(value)) {
            return false;
        }
        if (holder.weightG == null || score >= holder.weightScore) {
            holder.weightG = value;
            holder.weightScore = score;
        }
        registerCandidate(candidates, strategyHits, new DimensionCandidate(raw, value + "g", "weightG", strategy, source, round3(score)));
        return true;
    }

    private static void registerCandidate(
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits,
            DimensionCandidate candidate
    ) {
        if (candidate == null) {
            return;
        }
        candidates.add(candidate);
        strategyHits.merge(candidate.strategy(), 1, Integer::sum);
    }

    private static Integer firstDimension(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            Integer value = toMillimeters(matcher.group(1), matcher.group(2));
            if (isValidDimension(value)) {
                return value;
            }
        }
        return null;
    }

    private static Integer parseDimensionValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher matcher = Pattern.compile("(?i)(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m|pol|\"|in|inch|inches)?").matcher(raw);
        if (!matcher.find()) {
            return null;
        }
        return toMillimeters(matcher.group(1), firstNonBlank(unitOrNull(matcher.group(2)), "mm"));
    }

    private static Integer parseWeightValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher matcher = Pattern.compile("(?i)(\\d{1,5}(?:[\\.,]\\d{1,3})?)\\s*(kg|g|gramas?|grams?)").matcher(raw);
        if (!matcher.find()) {
            return null;
        }
        return toGrams(matcher.group(1), matcher.group(2));
    }

    private static Integer toMillimeters(String numberRaw, String unitRaw) {
        Double number = parseNumber(numberRaw);
        String unit = unitOrNull(unitRaw);
        if (number == null || unit == null) {
            return null;
        }
        double multiplier = switch (unit) {
            case "MM" -> 1d;
            case "CM" -> 10d;
            case "M" -> 1000d;
            case "POL", "IN", "INCH", "INCHES", "\"" -> 25.4d;
            default -> 0d;
        };
        if (multiplier <= 0d) {
            return null;
        }
        return (int) Math.round(number * multiplier);
    }

    private static Integer toGrams(String numberRaw, String unitRaw) {
        Double number = parseNumber(numberRaw);
        String unit = unitOrNull(unitRaw);
        if (number == null || unit == null) {
            return null;
        }
        double grams = switch (unit) {
            case "KG" -> number * 1000d;
            case "G", "GRAMA", "GRAMAS", "GRAM", "GRAMS" -> number;
            default -> -1d;
        };
        if (grams <= 0d) {
            return null;
        }
        return (int) Math.round(grams);
    }

    private static String unitOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if ("POLEGADA".equals(normalized) || "POLEGADAS".equals(normalized)) {
            return "POL";
        }
        if ("GRAMA".equals(normalized) || "GRAMAS".equals(normalized)) {
            return normalized;
        }
        return normalized;
    }

    private static Double parseNumber(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().replaceAll("\\s+", "");
        if (value.contains(",") && value.contains(".")) {
            if (value.lastIndexOf(',') > value.lastIndexOf('.')) {
                value = value.replace(".", "").replace(',', '.');
            } else {
                value = value.replace(",", "");
            }
        } else if (value.contains(",")) {
            value = value.replace(',', '.');
        }
        try {
            return Double.parseDouble(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String detectPackageType(String normalizedText) {
        if (normalizedText == null || normalizedText.isBlank()) {
            return null;
        }
        if (normalizedText.contains("caixa")) return "CAIXA";
        if (normalizedText.contains("envelope")) return "ENVELOPE";
        if (normalizedText.contains("blister")) return "BLISTER";
        if (normalizedText.contains("pacote")) return "PACOTE";
        if (normalizedText.contains("kit")) return "KIT";
        return null;
    }

    private static String detectSourceTag(String normalizedText) {
        if (DatasetTextHeuristics.containsAny(normalizedText, ESTIMATE_HINTS)) {
            return "estimate";
        }
        if (DatasetTextHeuristics.containsAny(normalizedText, MANUAL_HINTS)) {
            return "manual";
        }
        if (DatasetTextHeuristics.containsAny(normalizedText, SPEC_HINTS)) {
            return "spec";
        }
        return "page";
    }

    private static String detectTextSource(String text) {
        String value = DatasetTextHeuristics.safe(text);
        if (value.contains("<") && value.contains(">")) {
            return "html-main";
        }
        return "plain-text";
    }

    private static boolean isValidDimension(Integer value) {
        return value != null && value >= 1 && value <= 5000;
    }

    private static boolean isValidWeight(Integer value) {
        return value != null && value >= 1 && value <= 200_000;
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return (second == null || second.isBlank()) ? null : second;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static double confidence(ValueHolder holder, String sourceTag) {
        double score = 0d;
        int dims = 0;
        double dimSum = 0d;
        if (holder.lengthMm != null) {
            dims++;
            dimSum += holder.lengthScore;
        }
        if (holder.widthMm != null) {
            dims++;
            dimSum += holder.widthScore;
        }
        if (holder.heightMm != null) {
            dims++;
            dimSum += holder.heightScore;
        }
        if (dims > 0) {
            score += Math.min(0.65d, (dimSum / dims) * 0.65d);
        }
        if (holder.weightG != null) {
            score += Math.min(0.30d, holder.weightScore * 0.30d);
        }
        if ("spec".equals(sourceTag) || "spec_table".equals(sourceTag)) {
            score += 0.05d;
        } else if ("manual".equals(sourceTag) || "jsonld".equals(sourceTag)) {
            score += 0.03d;
        } else if ("estimate".equals(sourceTag)) {
            score -= 0.20d;
        }
        return clamp01(score);
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        if (value < 0d) {
            return 0d;
        }
        if (value > 1d) {
            return 1d;
        }
        return value;
    }

    private static double round3(double value) {
        return Math.round(value * 1_000d) / 1_000d;
    }

    public record Dimensions(
            Integer lengthMm,
            Integer widthMm,
            Integer heightMm,
            Integer weightG,
            String packageType,
            String source,
            double confidence
    ) {
        public static Dimensions empty() {
            return new Dimensions(null, null, null, null, null, "", 0d);
        }

        public boolean hasAnyValue() {
            return lengthMm != null || widthMm != null || heightMm != null || weightG != null;
        }

        public boolean isComplete() {
            return lengthMm != null && widthMm != null && heightMm != null && weightG != null;
        }

        public boolean isEstimated() {
            return source != null && source.equalsIgnoreCase("estimate");
        }
    }

    public record DimensionCandidate(
            String rawCandidate,
            String normalizedValue,
            String field,
            String strategy,
            String source,
            double confidence
    ) {
    }

    public record DimensionsExtractionResult(
            Dimensions dimensions,
            List<DimensionCandidate> candidates,
            Map<String, Integer> strategyHits
    ) {
        public static DimensionsExtractionResult empty() {
            return new DimensionsExtractionResult(Dimensions.empty(), List.of(), Map.of());
        }
    }

    private static final class ValueHolder {
        private Integer lengthMm;
        private Integer widthMm;
        private Integer heightMm;
        private Integer weightG;
        private double lengthScore;
        private double widthScore;
        private double heightScore;
        private double weightScore;
    }
}
