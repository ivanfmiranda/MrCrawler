package tools.dataset;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import tools.dataset.signals.DimensionsNormalizer;
import tools.dataset.signals.PartNumberExtractor;
import tools.dataset.signals.PartCodesNormalizer;
import tools.dataset.signals.SpecBlockExtractor;
import tools.dataset.signals.StructuredSignalExtractor;
import tools.dataset.signals.StructuredSignals;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AutomotiveSignalsExtractor {
    private static final Pattern MODEL_WITH_PREFIX_PATTERN = Pattern.compile(
            "(?i)\\b(?:classe|class|serie|s[eé]rie|modelo|linha)\\s+([a-z0-9]{1,6})\\b"
    );
    private static final Pattern MODEL_CODE_PATTERN = Pattern.compile("\\b([A-Z]{1,3}\\d{2,3})\\b");
    private static final Pattern GENERATION_CODE_PATTERN = Pattern.compile(
            "(?i)\\b(?:w\\d{2,3}|x\\d{2,3}|g\\d{2,3}|f\\d{2,3}|e\\d{2,3}|b\\d{1,2}|mk\\d{1,2}|c\\d{2,3}|a\\d{1,2}|q\\d{1,2})\\b"
    );
    private static final Pattern PARA_APPLICATION_PATTERN = Pattern.compile(
            "(?i)\\bpara\\s+(?:[a-z0-9\\-]{2,}\\s+){0,3}[a-z0-9\\-]{2,}\\b"
    );
    private static final Set<String> COMMON_MODEL_TOKENS = Set.of(
            "w205", "w204", "w176", "x156", "w117", "g20", "g28", "glc", "glb", "gla", "cla", "tt", "ttrs"
    );
    private static final Set<String> PART_KEYWORDS = Set.of(
            "amortecedor", "pastilha", "filtro", "farol", "lente", "grade", "emblema",
            "parachoque", "para choque", "condensador", "evaporador", "compressor",
            "disco", "tambor", "embreagem", "bieleta", "coxim", "bomba", "correia", "rolamento", "pivo",
            "suspensao", "freio", "ar condicionado"
    );
    private static final Set<String> APPLICATION_HINTS = Set.of(
            "compativel", "compatibilidade", "serve em", "aplicacao", "aplica se", "aplica-se", "modelo", "ano"
    );
    private static final List<BrandAlias> BRAND_ALIASES = List.of(
            alias("audi", "audi"),
            alias("bmw", "bmw"),
            alias("mercedes", "mercedes", "mercedes benz", "benz"),
            alias("volkswagen", "volkswagen", "vw"),
            alias("chevrolet", "chevrolet"),
            alias("fiat", "fiat"),
            alias("ford", "ford"),
            alias("toyota", "toyota"),
            alias("honda", "honda"),
            alias("hyundai", "hyundai"),
            alias("renault", "renault"),
            alias("peugeot", "peugeot"),
            alias("citroen", "citroen"),
            alias("nissan", "nissan"),
            alias("kia", "kia"),
            alias("jeep", "jeep"),
            alias("land rover", "land rover"),
            alias("volvo", "volvo"),
            alias("mitsubishi", "mitsubishi"),
            alias("subaru", "subaru"),
            alias("porsche", "porsche")
    );

    private final ObjectMapper mapper;
    private final PartNumberExtractor partNumberExtractor;
    private final PartCodesNormalizer partCodesNormalizer;
    private final DimensionsNormalizer dimensionsNormalizer;
    private final StructuredSignalExtractor structuredSignalExtractor;

    public AutomotiveSignalsExtractor() {
        this(new ObjectMapper());
    }

    public AutomotiveSignalsExtractor(ObjectMapper mapper) {
        this(mapper, new PartNumberExtractor(), new DimensionsNormalizer(), new SpecBlockExtractor());
    }

    AutomotiveSignalsExtractor(
            ObjectMapper mapper,
            PartNumberExtractor partNumberExtractor,
            DimensionsNormalizer dimensionsNormalizer
    ) {
        this(mapper, partNumberExtractor, dimensionsNormalizer, new SpecBlockExtractor());
    }

    AutomotiveSignalsExtractor(
            ObjectMapper mapper,
            PartNumberExtractor partNumberExtractor,
            DimensionsNormalizer dimensionsNormalizer,
            StructuredSignalExtractor structuredSignalExtractor
    ) {
        this.mapper = mapper;
        this.partNumberExtractor = partNumberExtractor == null ? new PartNumberExtractor() : partNumberExtractor;
        this.partCodesNormalizer = new PartCodesNormalizer(this.partNumberExtractor);
        this.dimensionsNormalizer = dimensionsNormalizer == null ? new DimensionsNormalizer() : dimensionsNormalizer;
        this.structuredSignalExtractor = structuredSignalExtractor == null ? new SpecBlockExtractor() : structuredSignalExtractor;
    }

    public Signals extract(String title, String chunk, List<String> terms) {
        return extractWithEvidence(title, chunk, terms, ContentType.UNKNOWN, ExtractionMode.DISCOVER).signals();
    }

    public Signals extract(String title, String chunk, List<String> terms, ContentType contentType) {
        return extractWithEvidence(title, chunk, terms, contentType, ExtractionMode.DISCOVER).signals();
    }

    public Signals extract(String title, String chunk, List<String> terms, ContentType contentType, ExtractionMode mode) {
        return extractWithEvidence(title, chunk, terms, contentType, mode).signals();
    }

    public ExtractionResult extractWithEvidence(
            String title,
            String chunk,
            List<String> terms,
            ContentType contentType,
            ExtractionMode mode
    ) {
        ExtractionMode safeMode = mode == null ? ExtractionMode.DISCOVER : mode;
        String merged = DatasetTextHeuristics.compactWhitespace(
                DatasetTextHeuristics.safe(title) + " " + DatasetTextHeuristics.safe(chunk) + " " + String.join(" ", safeTerms(terms))
        );
        String normalized = DatasetTextHeuristics.normalizeForSearch(merged);
        StructuredSignals structuredSignals = extractStructuredSignals(chunk, merged);
        LinkedHashSet<String> brandMentions = new LinkedHashSet<>();
        for (BrandAlias alias : BRAND_ALIASES) {
            if (alias.matches(normalized)) {
                brandMentions.add(alias.canonical());
            }
        }

        LinkedHashSet<String> years = new LinkedHashSet<>(DatasetTextHeuristics.detectYears(merged));
        LinkedHashSet<String> models = new LinkedHashSet<>();
        Matcher byPrefix = MODEL_WITH_PREFIX_PATTERN.matcher(merged);
        while (byPrefix.find()) {
            String value = byPrefix.group(1);
            if (value == null || value.isBlank()) {
                continue;
            }
            if (value.length() >= 2) {
                models.add(value.toUpperCase());
            }
        }
        Matcher byCode = MODEL_CODE_PATTERN.matcher(merged);
        while (byCode.find()) {
            String value = byCode.group(1);
            if (value == null || value.isBlank()) {
                continue;
            }
            if (value.matches("\\d{4}")) {
                continue;
            }
            models.add(value.toUpperCase());
        }
        for (String token : COMMON_MODEL_TOKENS) {
            if (normalized.contains(token)) {
                models.add(token.toUpperCase());
            }
        }
        LinkedHashSet<String> generationCodes = detectGenerationCodes(normalized, models);

        LinkedHashSet<String> parts = new LinkedHashSet<>();
        for (String keyword : PART_KEYWORDS) {
            String normalizedKeyword = DatasetTextHeuristics.normalizeForSearch(keyword);
            if (normalized.contains(normalizedKeyword)) {
                parts.add(keyword);
            }
        }
        List<String> inferredPartNumbers = partNumberExtractor.extract(merged);
        PartCodesNormalizer.CodesExtractionResult codeResult = partCodesNormalizer.extractWithEvidence(merged);
        List<PartCodesNormalizer.PartCode> codes = mergeCodes(
                structuredSignals == null ? List.of() : structuredSignals.codes(),
                codeResult == null ? List.of() : codeResult.codes()
        );
        LinkedHashSet<String> partNumbers = new LinkedHashSet<>(inferredPartNumbers);
        for (PartCodesNormalizer.PartCode code : codes) {
            if (code == null || code.value() == null || code.value().isBlank()) {
                continue;
            }
            String type = DatasetTextHeuristics.safe(code.type()).toUpperCase();
            if ("EAN".equals(type)) {
                continue;
            }
            partNumbers.add(code.value());
        }
        DimensionsNormalizer.DimensionsExtractionResult dimensionsResult = dimensionsNormalizer.extractWithEvidence(merged);
        DimensionsNormalizer.Dimensions dimensions = mergeDimensions(
                structuredSignals == null ? DimensionsNormalizer.Dimensions.empty() : structuredSignals.dimensions(),
                dimensionsResult == null ? DimensionsNormalizer.Dimensions.empty() : dimensionsResult.dimensions()
        );

        ContextEvidence context = detectContext(normalized, years, parts, generationCodes);
        LinkedHashSet<String> vehicleBrands = new LinkedHashSet<>();
        if (!brandMentions.isEmpty() && context.qualifiesForVehicleBrand(contentType, safeMode)) {
            vehicleBrands.addAll(brandMentions);
        }
        LinkedHashSet<String> lowConfidenceBrandMentions = new LinkedHashSet<>(brandMentions);
        lowConfidenceBrandMentions.removeAll(vehicleBrands);

        Signals signals = new Signals(
                List.copyOf(brandMentions),
                List.copyOf(brandMentions),
                List.copyOf(vehicleBrands),
                List.copyOf(lowConfidenceBrandMentions),
                context.toTags(),
                List.copyOf(years),
                List.copyOf(models),
                List.copyOf(parts),
                List.copyOf(partNumbers),
                List.copyOf(codes),
                dimensions == null ? DimensionsNormalizer.Dimensions.empty() : dimensions
        );
        ExtractionEvidence evidence = new ExtractionEvidence(
                mergeCodeCandidates(
                        structuredSignals == null ? List.of() : structuredSignals.codeCandidates(),
                        codeResult == null ? List.of() : codeResult.candidates()
                ),
                mergeCounts(
                        structuredSignals == null ? Map.of() : structuredSignals.codeStrategyHits(),
                        codeResult == null ? Map.of() : codeResult.strategyHits()
                ),
                mergeDimensionCandidates(
                        structuredSignals == null ? List.of() : structuredSignals.dimensionCandidates(),
                        dimensionsResult == null ? List.of() : dimensionsResult.candidates()
                ),
                mergeCounts(
                        structuredSignals == null ? Map.of() : structuredSignals.dimensionStrategyHits(),
                        dimensionsResult == null ? Map.of() : dimensionsResult.strategyHits()
                )
        );
        return new ExtractionResult(signals, evidence);
    }

    public ObjectNode toJson(Signals signals) {
        Signals safe = signals == null ? Signals.empty() : signals;
        ObjectNode node = mapper.createObjectNode();
        node.set("brandsDetected", toArray(safe.brandsDetected()));
        node.set("brandMentions", toArray(safe.brandMentions()));
        node.set("vehicleBrands", toArray(safe.vehicleBrands()));
        node.set("lowConfidenceBrandMentions", toArray(safe.lowConfidenceBrandMentions()));
        node.set("brandContextEvidence", toArray(safe.brandContextEvidence()));
        node.set("yearsDetected", toArray(safe.yearsDetected()));
        node.set("modelsDetected", toArray(safe.modelsDetected()));
        node.set("partKeywords", toArray(safe.partKeywords()));
        node.set("partNumbersDetected", toArray(safe.partNumbersDetected()));
        node.set("codes", toCodesArray(safe.codes()));
        if (safe.dimensions() != null && (safe.dimensions().hasAnyValue() || safe.dimensions().packageType() != null)) {
            node.set("dimensions", toDimensionsNode(safe.dimensions()));
        }
        return node;
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("brands", BRAND_ALIASES.stream().map(BrandAlias::canonical).toList());
        map.put("partKeywords", PART_KEYWORDS);
        map.put("applicationHints", APPLICATION_HINTS);
        map.put("modelPatterns", List.of(
                MODEL_WITH_PREFIX_PATTERN.pattern(),
                MODEL_CODE_PATTERN.pattern(),
                GENERATION_CODE_PATTERN.pattern()
        ));
        map.put("vehicleBrandPolicy", Map.of(
                "brandsDetectedSource", "brandMentions_textual",
                "vehicleBrandsSource", "high_confidence_contextual",
                "modeAware", true
        ));
        map.put("partNumbers", partNumberExtractor.ruleSummary());
        if (structuredSignalExtractor instanceof SpecBlockExtractor specBlockExtractor) {
            map.put("structuredSpecBlocks", specBlockExtractor.ruleSummary());
        }
        map.put("codes", partCodesNormalizer.ruleSummary());
        map.put("dimensions", dimensionsNormalizer.ruleSummary());
        map.put("modeProfiles", Map.of(
                "DISCOVER", "high_recall_any_strong_evidence",
                "COMPATIBLE", "high_precision_conservative_non_product"
        ));
        return map;
    }

    private ArrayNode toArray(List<String> values) {
        ArrayNode array = mapper.createArrayNode();
        if (values == null) {
            return array;
        }
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            array.add(value);
        }
        return array;
    }

    private ArrayNode toCodesArray(List<PartCodesNormalizer.PartCode> values) {
        ArrayNode array = mapper.createArrayNode();
        if (values == null) {
            return array;
        }
        for (PartCodesNormalizer.PartCode code : values) {
            if (code == null || code.value() == null || code.value().isBlank()) {
                continue;
            }
            ObjectNode node = mapper.createObjectNode();
            node.put("type", DatasetTextHeuristics.safe(code.type()));
            node.put("value", DatasetTextHeuristics.safe(code.value()));
            if (code.brand() != null && !code.brand().isBlank()) {
                node.put("brand", code.brand());
            }
            node.put("confidence", code.confidence());
            if (code.provenance() != null && !code.provenance().isBlank()) {
                node.put("provenance", code.provenance());
            }
            array.add(node);
        }
        return array;
    }

    private ObjectNode toDimensionsNode(DimensionsNormalizer.Dimensions value) {
        ObjectNode node = mapper.createObjectNode();
        if (value == null) {
            return node;
        }
        if (value.lengthMm() != null) {
            node.put("lengthMm", value.lengthMm());
        }
        if (value.widthMm() != null) {
            node.put("widthMm", value.widthMm());
        }
        if (value.heightMm() != null) {
            node.put("heightMm", value.heightMm());
        }
        if (value.weightG() != null) {
            node.put("weightG", value.weightG());
        }
        if (value.packageType() != null && !value.packageType().isBlank()) {
            node.put("packageType", value.packageType());
        }
        if (value.source() != null && !value.source().isBlank()) {
            node.put("source", value.source());
        }
        node.put("confidence", value.confidence());
        return node;
    }

    private static List<String> safeTerms(List<String> terms) {
        if (terms == null || terms.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String value : terms) {
            if (value == null || value.isBlank()) {
                continue;
            }
            out.add(value);
        }
        return out;
    }

    private StructuredSignals extractStructuredSignals(String chunk, String mergedFallback) {
        if (structuredSignalExtractor == null) {
            return StructuredSignals.empty();
        }
        String html = DatasetTextHeuristics.safe(chunk);
        if (html.isBlank()) {
            html = DatasetTextHeuristics.safe(mergedFallback);
        }
        if (html.isBlank()) {
            return StructuredSignals.empty();
        }
        try {
            Document document = Jsoup.parse(html);
            return structuredSignalExtractor.extract(document);
        } catch (Exception ignored) {
            return StructuredSignals.empty();
        }
    }

    private static List<PartCodesNormalizer.PartCode> mergeCodes(
            List<PartCodesNormalizer.PartCode> preferred,
            List<PartCodesNormalizer.PartCode> fallback
    ) {
        LinkedHashMap<String, PartCodesNormalizer.PartCode> merged = new LinkedHashMap<>();
        putCodes(merged, preferred);
        putCodes(merged, fallback);
        return List.copyOf(merged.values());
    }

    private static void putCodes(
            Map<String, PartCodesNormalizer.PartCode> merged,
            List<PartCodesNormalizer.PartCode> values
    ) {
        if (values == null || values.isEmpty()) {
            return;
        }
        for (PartCodesNormalizer.PartCode code : values) {
            if (code == null || code.value() == null || code.value().isBlank()) {
                continue;
            }
            String key = DatasetTextHeuristics.safe(code.type()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(code.value()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(code.brand()).toUpperCase();
            PartCodesNormalizer.PartCode existing = merged.get(key);
            if (existing == null || code.confidence() >= existing.confidence()) {
                merged.put(key, code);
            }
        }
    }

    private static DimensionsNormalizer.Dimensions mergeDimensions(
            DimensionsNormalizer.Dimensions preferred,
            DimensionsNormalizer.Dimensions fallback
    ) {
        DimensionsNormalizer.Dimensions left = preferred == null ? DimensionsNormalizer.Dimensions.empty() : preferred;
        DimensionsNormalizer.Dimensions right = fallback == null ? DimensionsNormalizer.Dimensions.empty() : fallback;
        if (!left.hasAnyValue() && left.packageType() == null) {
            return right;
        }
        if (!right.hasAnyValue() && right.packageType() == null) {
            return left;
        }
        Integer length = left.lengthMm() != null ? left.lengthMm() : right.lengthMm();
        Integer width = left.widthMm() != null ? left.widthMm() : right.widthMm();
        Integer height = left.heightMm() != null ? left.heightMm() : right.heightMm();
        Integer weight = left.weightG() != null ? left.weightG() : right.weightG();
        String packageType = firstNonBlank(left.packageType(), right.packageType());
        String source = firstNonBlank(left.source(), right.source());
        double confidence = Math.max(left.confidence(), right.confidence());
        return new DimensionsNormalizer.Dimensions(
                length,
                width,
                height,
                weight,
                packageType,
                source,
                confidence
        );
    }

    private static List<PartCodesNormalizer.CodeCandidate> mergeCodeCandidates(
            List<PartCodesNormalizer.CodeCandidate> preferred,
            List<PartCodesNormalizer.CodeCandidate> fallback
    ) {
        LinkedHashMap<String, PartCodesNormalizer.CodeCandidate> merged = new LinkedHashMap<>();
        putCodeCandidates(merged, preferred);
        putCodeCandidates(merged, fallback);
        return List.copyOf(merged.values());
    }

    private static void putCodeCandidates(
            Map<String, PartCodesNormalizer.CodeCandidate> merged,
            List<PartCodesNormalizer.CodeCandidate> values
    ) {
        if (values == null || values.isEmpty()) {
            return;
        }
        for (PartCodesNormalizer.CodeCandidate candidate : values) {
            if (candidate == null || candidate.normalizedValue() == null || candidate.normalizedValue().isBlank()) {
                continue;
            }
            String key = DatasetTextHeuristics.safe(candidate.type()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(candidate.normalizedValue()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(candidate.strategy()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(candidate.source()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(candidate.provenance()).toUpperCase();
            PartCodesNormalizer.CodeCandidate existing = merged.get(key);
            if (existing == null || candidate.confidence() >= existing.confidence()) {
                merged.put(key, candidate);
            }
        }
    }

    private static List<DimensionsNormalizer.DimensionCandidate> mergeDimensionCandidates(
            List<DimensionsNormalizer.DimensionCandidate> preferred,
            List<DimensionsNormalizer.DimensionCandidate> fallback
    ) {
        LinkedHashMap<String, DimensionsNormalizer.DimensionCandidate> merged = new LinkedHashMap<>();
        putDimensionCandidates(merged, preferred);
        putDimensionCandidates(merged, fallback);
        return List.copyOf(merged.values());
    }

    private static void putDimensionCandidates(
            Map<String, DimensionsNormalizer.DimensionCandidate> merged,
            List<DimensionsNormalizer.DimensionCandidate> values
    ) {
        if (values == null || values.isEmpty()) {
            return;
        }
        for (DimensionsNormalizer.DimensionCandidate candidate : values) {
            if (candidate == null || candidate.normalizedValue() == null || candidate.normalizedValue().isBlank()) {
                continue;
            }
            String key = DatasetTextHeuristics.safe(candidate.field()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(candidate.normalizedValue()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(candidate.strategy()).toUpperCase() + "|"
                    + DatasetTextHeuristics.safe(candidate.source()).toUpperCase();
            DimensionsNormalizer.DimensionCandidate existing = merged.get(key);
            if (existing == null || candidate.confidence() >= existing.confidence()) {
                merged.put(key, candidate);
            }
        }
    }

    private static Map<String, Integer> mergeCounts(
            Map<String, Integer> preferred,
            Map<String, Integer> fallback
    ) {
        LinkedHashMap<String, Integer> merged = new LinkedHashMap<>();
        mergeInto(merged, preferred);
        mergeInto(merged, fallback);
        return Map.copyOf(merged);
    }

    private static void mergeInto(Map<String, Integer> target, Map<String, Integer> source) {
        if (source == null || source.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            String key = entry.getKey();
            Integer value = entry.getValue();
            if (key == null || key.isBlank() || value == null || value <= 0) {
                continue;
            }
            target.merge(key, value, Integer::sum);
        }
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return "";
    }

    private static LinkedHashSet<String> detectGenerationCodes(String normalizedText, Set<String> modelsDetected) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        Matcher matcher = GENERATION_CODE_PATTERN.matcher(DatasetTextHeuristics.safe(normalizedText));
        while (matcher.find()) {
            String token = matcher.group();
            if (token == null || token.isBlank()) {
                continue;
            }
            out.add(token.toUpperCase());
        }
        if (modelsDetected != null) {
            for (String model : modelsDetected) {
                if (model == null || model.isBlank()) {
                    continue;
                }
                if (GENERATION_CODE_PATTERN.matcher(model).find()) {
                    out.add(model.toUpperCase());
                }
            }
        }
        return out;
    }

    private static ContextEvidence detectContext(
            String normalizedText,
            Set<String> years,
            Set<String> parts,
            Set<String> generationCodes
    ) {
        boolean hasYear = years != null && !years.isEmpty();
        boolean hasPart = parts != null && !parts.isEmpty();
        boolean hasGeneration = generationCodes != null && !generationCodes.isEmpty();
        boolean hasApplicationHint = DatasetTextHeuristics.containsAny(normalizedText, APPLICATION_HINTS)
                || PARA_APPLICATION_PATTERN.matcher(DatasetTextHeuristics.safe(normalizedText)).find();
        return new ContextEvidence(hasYear, hasApplicationHint, hasPart, hasGeneration);
    }

    private static BrandAlias alias(String canonical, String... aliases) {
        List<String> values = new ArrayList<>();
        values.add(canonical);
        if (aliases != null) {
            for (String alias : aliases) {
                if (alias == null || alias.isBlank()) {
                    continue;
                }
                values.add(alias);
            }
        }
        List<Pattern> patterns = new ArrayList<>();
        for (String value : values) {
            String normalized = DatasetTextHeuristics.normalizeForSearch(value).trim();
            if (normalized.isBlank()) {
                continue;
            }
            String quoted = Pattern.quote(normalized).replace(" ", "\\E\\s+\\Q");
            patterns.add(Pattern.compile("\\b" + quoted + "\\b", Pattern.CASE_INSENSITIVE));
        }
        return new BrandAlias(canonical, List.copyOf(values), List.copyOf(patterns));
    }

    private record BrandAlias(String canonical, List<String> aliases, List<Pattern> patterns) {
        private boolean matches(String normalizedText) {
            String value = DatasetTextHeuristics.safe(normalizedText);
            for (Pattern pattern : patterns) {
                if (pattern.matcher(value).find()) {
                    return true;
                }
            }
            return false;
        }
    }

    private record ContextEvidence(
            boolean hasYear,
            boolean hasApplicationHint,
            boolean hasPartKeyword,
            boolean hasGenerationCode
    ) {
        private boolean qualifiesForVehicleBrand(ContentType contentType, ExtractionMode mode) {
            ContentType safeType = contentType == null ? ContentType.UNKNOWN : contentType;
            ExtractionMode safeMode = mode == null ? ExtractionMode.DISCOVER : mode;
            boolean anyStrongEvidence = hasYear || hasApplicationHint || hasPartKeyword || hasGenerationCode;

            if (safeMode == ExtractionMode.DISCOVER) {
                if (safeType == ContentType.CART_CHECKOUT) {
                    return false;
                }
                return anyStrongEvidence;
            }

            if (safeType == ContentType.PRODUCT) {
                return anyStrongEvidence;
            }
            if (safeType == ContentType.CART_CHECKOUT) {
                return false;
            }
            // Conservative mode outside PRODUCT to reduce compatibility false positives.
            return hasYear && hasGenerationCode && (hasApplicationHint || hasPartKeyword);
        }

        private List<String> toTags() {
            LinkedHashSet<String> tags = new LinkedHashSet<>();
            if (hasYear) {
                tags.add("year");
            }
            if (hasApplicationHint) {
                tags.add("application_hint");
            }
            if (hasPartKeyword) {
                tags.add("part_keyword");
            }
            if (hasGenerationCode) {
                tags.add("generation_code");
            }
            return List.copyOf(tags);
        }
    }

    public record Signals(
            List<String> brandsDetected,
            List<String> brandMentions,
            List<String> vehicleBrands,
            List<String> lowConfidenceBrandMentions,
            List<String> brandContextEvidence,
            List<String> yearsDetected,
            List<String> modelsDetected,
            List<String> partKeywords,
            List<String> partNumbersDetected,
            List<PartCodesNormalizer.PartCode> codes,
            DimensionsNormalizer.Dimensions dimensions
    ) {
        public static Signals empty() {
            return new Signals(
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    DimensionsNormalizer.Dimensions.empty()
            );
        }

        public boolean hasBrandOrYear() {
            return (brandMentions != null && !brandMentions.isEmpty())
                    || (yearsDetected != null && !yearsDetected.isEmpty());
        }

        public boolean hasCompleteDimensions() {
            return dimensions != null && dimensions.isComplete();
        }

        public boolean hasEstimatedDimensions() {
            return dimensions != null && dimensions.isEstimated();
        }

        public boolean hasUsefulCode() {
            if (codes != null) {
                for (PartCodesNormalizer.PartCode code : codes) {
                    if (PartCodesNormalizer.isUsefulCode(code)) {
                        return true;
                    }
                }
            }
            return partNumbersDetected != null && !partNumbersDetected.isEmpty();
        }
    }

    public record ExtractionEvidence(
            List<PartCodesNormalizer.CodeCandidate> codeCandidates,
            Map<String, Integer> codeStrategyHits,
            List<DimensionsNormalizer.DimensionCandidate> dimensionCandidates,
            Map<String, Integer> dimensionStrategyHits
    ) {
        public static ExtractionEvidence empty() {
            return new ExtractionEvidence(List.of(), Map.of(), List.of(), Map.of());
        }
    }

    public record ExtractionResult(
            Signals signals,
            ExtractionEvidence evidence
    ) {
        public static ExtractionResult empty() {
            return new ExtractionResult(Signals.empty(), ExtractionEvidence.empty());
        }
    }
}
