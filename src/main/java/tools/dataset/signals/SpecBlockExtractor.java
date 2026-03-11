package tools.dataset.signals;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SpecBlockExtractor implements StructuredSignalExtractor {
    private static final List<String> BLOCK_HINTS = List.of(
            "caracter",
            "especifica",
            "ficha",
            "detalhe",
            "spec",
            "attribute",
            "technical"
    );
    private static final List<String> DIM_HINTS = List.of(
            "altura",
            "height",
            "largura",
            "width",
            "comprimento",
            "length",
            "depth",
            "profundidade",
            "peso",
            "weight",
            "medidas",
            "dimens"
    );

    private static final Pattern HEIGHT_PATTERN = Pattern.compile(
            "(?i)(altura|height)\\s*[:\\-]?\\s*(\\d+[.,]?\\d*)\\s*(mm|cm|m)\\b"
    );
    private static final Pattern WIDTH_PATTERN = Pattern.compile(
            "(?i)(largura|width)\\s*[:\\-]?\\s*(\\d+[.,]?\\d*)\\s*(mm|cm|m)\\b"
    );
    private static final Pattern LENGTH_PATTERN = Pattern.compile(
            "(?i)(comprimento|length|depth)\\s*[:\\-]?\\s*(\\d+[.,]?\\d*)\\s*(mm|cm|m)\\b"
    );
    private static final Pattern WEIGHT_PATTERN = Pattern.compile(
            "(?i)(peso|weight)\\s*[:\\-]?\\s*(\\d+[.,]?\\d*)\\s*(kg|g)\\b"
    );
    private static final Pattern COMPACT_DIM_PATTERN = Pattern.compile(
            "(\\d+[.,]?\\d*)\\s*[xX×]\\s*(\\d+[.,]?\\d*)\\s*[xX×]\\s*(\\d+[.,]?\\d*)\\s*(mm|cm)\\b"
    );
    private static final Pattern LABELED_CODE_PATTERN = Pattern.compile(
            "(?i)(ean|gtin|sku|ref|refer[eê]ncia|c[oó]d(?:igo)?|mpn|oem)\\s*[:\\-]?\\s*([A-Z0-9\\-]{6,})\\b"
    );
    private static final Pattern EAN13_PATTERN = Pattern.compile("\\b\\d{13}\\b");
    private static final Pattern UPC12_PATTERN = Pattern.compile("\\b\\d{12}\\b");

    private static final Pattern URL_PATTERN = Pattern.compile("(?i)https?://|www\\.");
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?i)r\\$\\s?\\d|\\d{1,3}(?:\\.\\d{3})*,\\d{2}");
    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b");

    private static final String STRATEGY = "spec_table";
    private static final String SOURCE = "html-main";

    @Override
    public StructuredSignals extract(Document doc) {
        if (doc == null || doc.body() == null) {
            return StructuredSignals.empty();
        }
        List<Element> blocks = detectSpecBlocks(doc);
        if (blocks.isEmpty()) {
            return StructuredSignals.empty();
        }

        LinkedHashMap<String, PartCodesNormalizer.PartCode> codes = new LinkedHashMap<>();
        LinkedHashMap<String, PartCodesNormalizer.CodeCandidate> codeCandidates = new LinkedHashMap<>();
        LinkedHashMap<String, Integer> codeStrategyHits = new LinkedHashMap<>();
        LinkedHashMap<String, Integer> dimensionStrategyHits = new LinkedHashMap<>();
        List<DimensionsNormalizer.DimensionCandidate> dimensionCandidates = new ArrayList<>();
        DimensionAccumulator dimensions = new DimensionAccumulator();

        for (Element block : blocks) {
            List<String> lines = candidateLines(block);
            for (String line : lines) {
                parseDimensions(line, dimensions, dimensionCandidates, dimensionStrategyHits);
                parseCodes(line, codes, codeCandidates, codeStrategyHits);
            }
        }

        DimensionsNormalizer.Dimensions normalizedDimensions = dimensions.toDimensions();
        return new StructuredSignals(
                List.copyOf(codes.values()),
                normalizedDimensions,
                List.copyOf(codeCandidates.values()),
                Map.copyOf(codeStrategyHits),
                List.copyOf(dimensionCandidates),
                Map.copyOf(dimensionStrategyHits)
        );
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("blockHints", BLOCK_HINTS);
        summary.put("dimensionPatterns", List.of(
                HEIGHT_PATTERN.pattern(),
                WIDTH_PATTERN.pattern(),
                LENGTH_PATTERN.pattern(),
                COMPACT_DIM_PATTERN.pattern(),
                WEIGHT_PATTERN.pattern()
        ));
        summary.put("codePatterns", List.of(
                LABELED_CODE_PATTERN.pattern(),
                EAN13_PATTERN.pattern(),
                UPC12_PATTERN.pattern()
        ));
        summary.put("strategy", STRATEGY);
        return summary;
    }

    private static List<Element> detectSpecBlocks(Document doc) {
        LinkedHashSet<Element> selected = new LinkedHashSet<>();
        for (Element element : doc.getAllElements()) {
            if (element == null || element == doc || "html".equalsIgnoreCase(element.tagName())
                    || "head".equalsIgnoreCase(element.tagName())
                    || "body".equalsIgnoreCase(element.tagName())) {
                continue;
            }
            String normalized = DatasetTextHeuristics.normalizeForSearch(elementIdentityText(element));
            if (normalized.isBlank()) {
                continue;
            }
            if (!containsAny(normalized, BLOCK_HINTS)) {
                continue;
            }
            if (!looksLikeSpecBlock(element, normalized)) {
                continue;
            }
            selected.add(element);
        }
        if (selected.isEmpty()) {
            return List.of();
        }
        return selected.stream()
                .sorted(Comparator.comparingInt(Element::siblingIndex))
                .toList();
    }

    private static boolean looksLikeSpecBlock(Element element, String normalizedIdentity) {
        String tag = element.tagName().toLowerCase(Locale.ROOT);
        if ("table".equals(tag)) {
            return true;
        }
        int lineLikeItems = element.select("tr,li,dt,dd").size();
        if (lineLikeItems >= 2) {
            return true;
        }
        if (containsAny(normalizedIdentity, DIM_HINTS)) {
            return true;
        }
        String text = DatasetTextHeuristics.normalizeForSearch(element.text());
        return containsAny(text, DIM_HINTS) && text.length() >= 20;
    }

    private static List<String> candidateLines(Element block) {
        LinkedHashSet<String> lines = new LinkedHashSet<>();

        Elements rows = block.select("tr");
        for (Element row : rows) {
            Elements cells = row.select("th,td");
            if (cells.isEmpty()) {
                continue;
            }
            if (cells.size() == 1) {
                addLine(lines, cells.get(0).text());
                continue;
            }
            String key = DatasetTextHeuristics.compactWhitespace(cells.get(0).text());
            StringBuilder valueBuilder = new StringBuilder();
            for (int i = 1; i < cells.size(); i++) {
                String part = DatasetTextHeuristics.compactWhitespace(cells.get(i).text());
                if (part.isBlank()) {
                    continue;
                }
                if (valueBuilder.length() > 0) {
                    valueBuilder.append(' ');
                }
                valueBuilder.append(part);
            }
            String combined = key.isBlank() ? valueBuilder.toString() : key + ": " + valueBuilder;
            addLine(lines, combined);
        }

        for (Element item : block.select("li,p,dt,dd")) {
            addLine(lines, item.text());
        }

        addLine(lines, block.text());
        return List.copyOf(lines);
    }

    private static void addLine(LinkedHashSet<String> lines, String raw) {
        String value = DatasetTextHeuristics.compactWhitespace(raw);
        if (value.length() < 5) {
            return;
        }
        lines.add(value);
    }

    private static void parseDimensions(
            String line,
            DimensionAccumulator dimensions,
            List<DimensionsNormalizer.DimensionCandidate> candidates,
            Map<String, Integer> strategyHits
    ) {
        if (line == null || line.isBlank()) {
            return;
        }
        Matcher height = HEIGHT_PATTERN.matcher(line);
        while (height.find()) {
            Integer mm = toMillimeters(height.group(2), height.group(3));
            dimensions.setHeight(mm, line, candidates, strategyHits, 0.97d);
        }

        Matcher width = WIDTH_PATTERN.matcher(line);
        while (width.find()) {
            Integer mm = toMillimeters(width.group(2), width.group(3));
            dimensions.setWidth(mm, line, candidates, strategyHits, 0.97d);
        }

        Matcher length = LENGTH_PATTERN.matcher(line);
        while (length.find()) {
            Integer mm = toMillimeters(length.group(2), length.group(3));
            dimensions.setLength(mm, line, candidates, strategyHits, 0.97d);
        }

        Matcher compact = COMPACT_DIM_PATTERN.matcher(line);
        while (compact.find()) {
            Integer lengthMm = toMillimeters(compact.group(1), compact.group(4));
            Integer widthMm = toMillimeters(compact.group(2), compact.group(4));
            Integer heightMm = toMillimeters(compact.group(3), compact.group(4));
            dimensions.setLength(lengthMm, compact.group(), candidates, strategyHits, 0.95d);
            dimensions.setWidth(widthMm, compact.group(), candidates, strategyHits, 0.95d);
            dimensions.setHeight(heightMm, compact.group(), candidates, strategyHits, 0.95d);
        }

        Matcher weight = WEIGHT_PATTERN.matcher(line);
        while (weight.find()) {
            Integer grams = toGrams(weight.group(2), weight.group(3));
            dimensions.setWeight(grams, line, candidates, strategyHits, 0.96d);
        }
    }

    private static void parseCodes(
            String line,
            Map<String, PartCodesNormalizer.PartCode> codes,
            Map<String, PartCodesNormalizer.CodeCandidate> candidates,
            Map<String, Integer> strategyHits
    ) {
        if (line == null || line.isBlank()) {
            return;
        }
        Matcher labeled = LABELED_CODE_PATTERN.matcher(line);
        while (labeled.find()) {
            String label = DatasetTextHeuristics.safe(labeled.group(1));
            String rawValue = DatasetTextHeuristics.safe(labeled.group(2));
            PartCodesNormalizer.PartCodeType type = mapLabelToType(label);
            String normalized = normalizeCode(rawValue, type);
            if (!isValidCode(type, line, normalized)) {
                continue;
            }
            double confidence = type == PartCodesNormalizer.PartCodeType.EAN ? 0.99d : 0.96d;
            String provenance = "spec_block:labeled_" + normalizeLabel(label);
            registerCode(codes, candidates, strategyHits, type, normalized, null, confidence, provenance, rawValue);
        }

        Matcher ean13 = EAN13_PATTERN.matcher(line);
        while (ean13.find()) {
            String digits = ean13.group();
            if (!isValidCode(PartCodesNormalizer.PartCodeType.EAN, line, digits)) {
                continue;
            }
            registerCode(
                    codes,
                    candidates,
                    strategyHits,
                    PartCodesNormalizer.PartCodeType.EAN,
                    digits,
                    null,
                    0.98d,
                    "spec_block:ean13",
                    digits
            );
        }

        Matcher upc12 = UPC12_PATTERN.matcher(line);
        while (upc12.find()) {
            String digits = upc12.group();
            if (!isValidCode(PartCodesNormalizer.PartCodeType.EAN, line, digits)) {
                continue;
            }
            registerCode(
                    codes,
                    candidates,
                    strategyHits,
                    PartCodesNormalizer.PartCodeType.EAN,
                    digits,
                    null,
                    0.96d,
                    "spec_block:upc12",
                    digits
            );
        }
    }

    private static void registerCode(
            Map<String, PartCodesNormalizer.PartCode> codes,
            Map<String, PartCodesNormalizer.CodeCandidate> candidates,
            Map<String, Integer> strategyHits,
            PartCodesNormalizer.PartCodeType type,
            String normalized,
            String brand,
            double confidence,
            String provenance,
            String raw
    ) {
        if (normalized == null || normalized.isBlank()) {
            return;
        }
        String key = type.name() + "|" + normalized + "|" + DatasetTextHeuristics.safe(brand).toUpperCase(Locale.ROOT);
        PartCodesNormalizer.PartCode existing = codes.get(key);
        PartCodesNormalizer.PartCode current = new PartCodesNormalizer.PartCode(
                type.name(),
                normalized,
                brand,
                round3(confidence),
                provenance
        );
        if (existing == null || current.confidence() >= existing.confidence()) {
            codes.put(key, current);
        }
        PartCodesNormalizer.CodeCandidate candidate = new PartCodesNormalizer.CodeCandidate(
                DatasetTextHeuristics.compactWhitespace(raw),
                normalized,
                type.name(),
                STRATEGY,
                SOURCE,
                round3(confidence),
                provenance
        );
        PartCodesNormalizer.CodeCandidate existingCandidate = candidates.get(key);
        if (existingCandidate == null || candidate.confidence() >= existingCandidate.confidence()) {
            candidates.put(key, candidate);
        }
        strategyHits.merge(STRATEGY, 1, Integer::sum);
    }

    private static Integer toMillimeters(String rawNumber, String rawUnit) {
        Double value = parseNumber(rawNumber);
        if (value == null) {
            return null;
        }
        String unit = DatasetTextHeuristics.safe(rawUnit).toUpperCase(Locale.ROOT);
        double multiplier = switch (unit) {
            case "MM" -> 1d;
            case "CM" -> 10d;
            case "M" -> 1_000d;
            default -> -1d;
        };
        if (multiplier <= 0d) {
            return null;
        }
        int out = (int) Math.round(value * multiplier);
        return out >= 1 && out <= 5_000 ? out : null;
    }

    private static Integer toGrams(String rawNumber, String rawUnit) {
        Double value = parseNumber(rawNumber);
        if (value == null) {
            return null;
        }
        String unit = DatasetTextHeuristics.safe(rawUnit).toUpperCase(Locale.ROOT);
        double multiplier = switch (unit) {
            case "G" -> 1d;
            case "KG" -> 1_000d;
            default -> -1d;
        };
        if (multiplier <= 0d) {
            return null;
        }
        int out = (int) Math.round(value * multiplier);
        return out >= 1 && out <= 200_000 ? out : null;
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

    private static PartCodesNormalizer.PartCodeType mapLabelToType(String rawLabel) {
        String label = normalizeLabel(rawLabel);
        if (label.startsWith("EAN") || label.startsWith("GTIN")) {
            return PartCodesNormalizer.PartCodeType.EAN;
        }
        if (label.startsWith("REF") || label.startsWith("REFER")) {
            return PartCodesNormalizer.PartCodeType.CROSS_REF;
        }
        if (label.startsWith("SKU") || label.startsWith("COD") || label.startsWith("CODIGO")) {
            return PartCodesNormalizer.PartCodeType.SKU_SELLER;
        }
        return PartCodesNormalizer.PartCodeType.OEM;
    }

    private static String normalizeLabel(String rawLabel) {
        return DatasetTextHeuristics.normalizeForSearch(rawLabel)
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]", "");
    }

    private static String normalizeCode(String raw, PartCodesNormalizer.PartCodeType type) {
        String value = DatasetTextHeuristics.safe(raw).toUpperCase(Locale.ROOT);
        if (type == PartCodesNormalizer.PartCodeType.EAN) {
            return value.replaceAll("[^0-9]", "");
        }
        return value.replaceAll("[^A-Z0-9]", "");
    }

    private static boolean isValidCode(PartCodesNormalizer.PartCodeType type, String rawLine, String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return false;
        }
        String source = DatasetTextHeuristics.safe(rawLine).toUpperCase(Locale.ROOT);
        if (URL_PATTERN.matcher(source).find() || PRICE_PATTERN.matcher(source).find()) {
            return false;
        }
        if (type == PartCodesNormalizer.PartCodeType.EAN) {
            return isValidGtin(normalized);
        }
        if (normalized.length() < 6) {
            return false;
        }
        if (YEAR_PATTERN.matcher(normalized).matches()) {
            return false;
        }
        if (normalized.matches("\\d{4}")) {
            int year = Integer.parseInt(normalized);
            if (year >= 1900 && year <= 2099) {
                return false;
            }
        }
        return true;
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

    private static boolean containsAny(String text, List<String> terms) {
        if (text == null || text.isBlank() || terms == null || terms.isEmpty()) {
            return false;
        }
        for (String term : terms) {
            if (term == null || term.isBlank()) {
                continue;
            }
            if (text.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private static String elementIdentityText(Element element) {
        if (element == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        append(out, element.id());
        append(out, element.className());
        append(out, element.attr("name"));
        append(out, element.attr("aria-label"));
        append(out, element.attr("data-section"));
        append(out, element.attr("data-testid"));
        append(out, element.tagName());
        append(out, element.ownText());
        return DatasetTextHeuristics.compactWhitespace(out.toString());
    }

    private static void append(StringBuilder out, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (out.length() > 0) {
            out.append(' ');
        }
        out.append(value);
    }

    private static double round3(double value) {
        return Math.round(Math.max(0d, Math.min(1d, value)) * 1_000d) / 1_000d;
    }

    private static final class DimensionAccumulator {
        private Integer lengthMm;
        private Integer widthMm;
        private Integer heightMm;
        private Integer weightG;
        private double lengthScore;
        private double widthScore;
        private double heightScore;
        private double weightScore;

        private void setLength(
                Integer value,
                String raw,
                List<DimensionsNormalizer.DimensionCandidate> candidates,
                Map<String, Integer> strategyHits,
                double score
        ) {
            if (value == null) {
                return;
            }
            if (lengthMm == null || score >= lengthScore) {
                lengthMm = value;
                lengthScore = score;
            }
            registerCandidate(candidates, strategyHits, raw, value + "mm", "lengthMm", score);
        }

        private void setWidth(
                Integer value,
                String raw,
                List<DimensionsNormalizer.DimensionCandidate> candidates,
                Map<String, Integer> strategyHits,
                double score
        ) {
            if (value == null) {
                return;
            }
            if (widthMm == null || score >= widthScore) {
                widthMm = value;
                widthScore = score;
            }
            registerCandidate(candidates, strategyHits, raw, value + "mm", "widthMm", score);
        }

        private void setHeight(
                Integer value,
                String raw,
                List<DimensionsNormalizer.DimensionCandidate> candidates,
                Map<String, Integer> strategyHits,
                double score
        ) {
            if (value == null) {
                return;
            }
            if (heightMm == null || score >= heightScore) {
                heightMm = value;
                heightScore = score;
            }
            registerCandidate(candidates, strategyHits, raw, value + "mm", "heightMm", score);
        }

        private void setWeight(
                Integer value,
                String raw,
                List<DimensionsNormalizer.DimensionCandidate> candidates,
                Map<String, Integer> strategyHits,
                double score
        ) {
            if (value == null) {
                return;
            }
            if (weightG == null || score >= weightScore) {
                weightG = value;
                weightScore = score;
            }
            registerCandidate(candidates, strategyHits, raw, value + "g", "weightG", score);
        }

        private DimensionsNormalizer.Dimensions toDimensions() {
            if (lengthMm == null && widthMm == null && heightMm == null && weightG == null) {
                return DimensionsNormalizer.Dimensions.empty();
            }
            int count = 0;
            double score = 0d;
            if (lengthMm != null) {
                count++;
                score += lengthScore;
            }
            if (widthMm != null) {
                count++;
                score += widthScore;
            }
            if (heightMm != null) {
                count++;
                score += heightScore;
            }
            if (weightG != null) {
                count++;
                score += weightScore;
            }
            double avg = count == 0 ? 0d : score / count;
            double confidence = Math.min(1d, 0.60d + avg * 0.30d + (count / 4.0d) * 0.10d);
            return new DimensionsNormalizer.Dimensions(
                    lengthMm,
                    widthMm,
                    heightMm,
                    weightG,
                    null,
                    STRATEGY,
                    round3(confidence)
            );
        }

        private static void registerCandidate(
                List<DimensionsNormalizer.DimensionCandidate> candidates,
                Map<String, Integer> strategyHits,
                String raw,
                String normalized,
                String field,
                double score
        ) {
            candidates.add(new DimensionsNormalizer.DimensionCandidate(
                    DatasetTextHeuristics.compactWhitespace(raw),
                    normalized,
                    field,
                    STRATEGY,
                    SOURCE,
                    round3(score)
            ));
            strategyHits.merge(STRATEGY, 1, Integer::sum);
        }
    }
}
