package tools.dataset.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import tools.dataset.DatasetTextHeuristics;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ProductPageExtractor {
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?i)R\\$\\s*(\\d{1,3}(?:\\.\\d{3})*(?:,\\d{2})|\\d+(?:[\\.,]\\d{2}))");
    private static final Pattern TYPE_SPLIT = Pattern.compile("[,\\s]+");

    private final ObjectMapper mapper;
    private final CodesExtractor codesExtractor;
    private final DimensionsParser dimensionsParser;

    public ProductPageExtractor() {
        this(new ObjectMapper(), new CodesExtractor(), new DimensionsParser());
    }

    public ProductPageExtractor(ObjectMapper mapper, CodesExtractor codesExtractor, DimensionsParser dimensionsParser) {
        this.mapper = mapper == null ? new ObjectMapper() : mapper;
        this.codesExtractor = codesExtractor == null ? new CodesExtractor() : codesExtractor;
        this.dimensionsParser = dimensionsParser == null ? new DimensionsParser() : dimensionsParser;
    }

    public ProductEntity extract(String sourceUrl, String canonicalUrl, String html) {
        String safeSourceUrl = DatasetTextHeuristics.safe(sourceUrl);
        String safeCanonicalUrl = DatasetTextHeuristics.safe(canonicalUrl).isBlank() ? safeSourceUrl : DatasetTextHeuristics.safe(canonicalUrl);
        String safeHtml = DatasetTextHeuristics.safe(html);
        if (safeHtml.isBlank()) {
            return emptyEntity(safeSourceUrl, safeCanonicalUrl);
        }

        Document document = Jsoup.parse(safeHtml, safeSourceUrl);
        ValueBag bag = new ValueBag();
        EvidenceBuilder evidence = new EvidenceBuilder(safeCanonicalUrl);

        boolean hasJsonLd = extractJsonLd(document, bag, evidence);
        extractMicrodata(document, bag, evidence);
        extractMeta(document, bag, evidence);

        String text = DatasetTextHeuristics.compactWhitespace(document.title() + " " + document.text());
        if (bag.name.isBlank()) {
            bag.pickName(document.title(), 0.5d);
            if (!bag.name.isBlank()) {
                evidence.add("name", "title", "document.title", bag.name, 0.5d);
            }
        }

        if (bag.description.isBlank()) {
            String metaDesc = attr(document, "meta[name=description]", "content");
            if (!metaDesc.isBlank()) {
                bag.pickDescription(metaDesc, 0.6d);
                evidence.add("description", "meta", "meta[name=description]", metaDesc, 0.6d);
            }
        }

        if (bag.price == null) {
            Matcher price = PRICE_PATTERN.matcher(document.text());
            if (price.find()) {
                bag.pickPrice(parsePrice(price.group(1)), 0.55d);
                bag.currency = bag.currency.isBlank() ? "BRL" : bag.currency;
                evidence.add("price", "regex", "text:R$", price.group(), 0.55d);
            }
        }

        for (ProductCode code : codesExtractor.extract(text, bag.brand)) {
            bag.putCode(code);
            evidence.add("code", "regex", code.provenance(), code.value(), code.confidence());
        }
        bag.mergeDimensions(dimensionsParser.parse(text), evidence, "regex", "text");

        List<ProductCode> codes = bag.codes.values().stream()
                .sorted(Comparator.comparing(ProductCode::type).thenComparing(ProductCode::value))
                .toList();
        ProductDimensions dimensions = bag.dimensions;

        List<String> images = new ArrayList<>(bag.images);
        images.sort(String::compareToIgnoreCase);

        boolean usefulCode = codes.stream().anyMatch(ProductCode::isUseful);
        boolean dims3d = dimensions != null && dimensions.isThreeDimensional();
        boolean highConfidenceJsonLd = hasJsonLd && usefulCode && dims3d;

        String id = stableId(safeCanonicalUrl, bag.name, codes, dimensions);
        double confidence = confidenceScore(bag.name, bag.brand, codes, dimensions, evidence.distinctSources(), highConfidenceJsonLd);

        return new ProductEntity(
                id,
                safeSourceUrl,
                safeCanonicalUrl,
                bag.name,
                bag.brand,
                bag.description,
                bag.price,
                bag.currency,
                List.copyOf(images),
                List.copyOf(codes),
                dimensions == null ? ProductDimensions.empty() : dimensions,
                evidence.build(),
                highConfidenceJsonLd,
                confidence
        );
    }

    private boolean extractJsonLd(Document document, ValueBag bag, EvidenceBuilder evidence) {
        boolean found = false;
        Elements scripts = document.select("script[type=application/ld+json]");
        for (Element script : scripts) {
            String raw = script.data();
            if (raw == null || raw.isBlank()) {
                raw = script.html();
            }
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                JsonNode root = mapper.readTree(raw);
                List<JsonNode> nodes = new ArrayList<>();
                flatten(root, nodes);
                for (JsonNode node : nodes) {
                    if (!isProductNode(node)) {
                        continue;
                    }
                    found = true;
                    pickTextField(node, "name", "name", 0.95d, bag, evidence);
                    pickTextField(node, "description", "description", 0.85d, bag, evidence);
                    String brand = extractBrand(node);
                    if (!brand.isBlank()) {
                        bag.pickBrand(brand, 0.95d);
                        evidence.add("brand", "jsonld", "brand", brand, 0.95d);
                    }
                    for (String image : imagesFromNode(node.get("image"))) {
                        if (bag.images.add(image)) {
                            evidence.add("image", "jsonld", "image", image, 0.8d);
                        }
                    }
                    collectJsonLdCodes(node, bag, evidence, "");
                    collectJsonLdDimensions(node, bag, evidence, "");
                    collectOffers(node, bag, evidence);
                    collectAdditionalProperty(node, bag, evidence);
                }
            } catch (Exception ignored) {
            }
        }
        return found;
    }

    private void extractMicrodata(Document document, ValueBag bag, EvidenceBuilder evidence) {
        Elements products = document.select("[itemtype*=Product], [itemtype*=product]");
        for (Element product : products) {
            String name = firstAttrOrText(product, "[itemprop=name]", "content");
            if (!name.isBlank()) {
                bag.pickName(name, 0.84d);
                evidence.add("name", "microdata", "itemprop=name", name, 0.84d);
            }
            String brand = firstAttrOrText(product, "[itemprop=brand], [itemprop=manufacturer]", "content");
            if (!brand.isBlank()) {
                bag.pickBrand(brand, 0.82d);
                evidence.add("brand", "microdata", "itemprop=brand", brand, 0.82d);
            }
            collectMicrodataCode(product, "gtin13", "GTIN", 0.9d, bag, evidence);
            collectMicrodataCode(product, "gtin14", "GTIN", 0.9d, bag, evidence);
            collectMicrodataCode(product, "sku", "SKU", 0.82d, bag, evidence);
            collectMicrodataCode(product, "mpn", "MPN", 0.88d, bag, evidence);
            collectMicrodataCode(product, "productID", "OEM", 0.82d, bag, evidence);
            String weight = firstAttrOrText(product, "[itemprop=weight]", "content");
            Integer grams = dimensionsParser.parseWeightValue(weight);
            if (grams != null) {
                bag.mergeDimensions(new ProductDimensions(null, null, null, grams, "microdata", 0.78d), evidence, "microdata", "itemprop=weight");
            }
        }
    }

    private void extractMeta(Document document, ValueBag bag, EvidenceBuilder evidence) {
        String ogTitle = attr(document, "meta[property=og:title]", "content");
        if (!ogTitle.isBlank()) {
            bag.pickName(ogTitle, 0.70d);
            evidence.add("name", "meta", "og:title", ogTitle, 0.70d);
        }
        String ogDesc = attr(document, "meta[property=og:description]", "content");
        if (!ogDesc.isBlank()) {
            bag.pickDescription(ogDesc, 0.65d);
            evidence.add("description", "meta", "og:description", ogDesc, 0.65d);
        }
        String ogImage = attr(document, "meta[property=og:image]", "content");
        if (!ogImage.isBlank() && bag.images.add(ogImage)) {
            evidence.add("image", "meta", "og:image", ogImage, 0.65d);
        }
    }

    private void collectOffers(JsonNode node, ValueBag bag, EvidenceBuilder evidence) {
        JsonNode offers = node.get("offers");
        if (offers == null || offers.isNull()) {
            return;
        }
        if (offers.isArray()) {
            for (JsonNode offer : offers) {
                collectOffer(offer, bag, evidence, "offers[]");
            }
        } else {
            collectOffer(offers, bag, evidence, "offers");
        }
    }

    private void collectOffer(JsonNode offer, ValueBag bag, EvidenceBuilder evidence, String path) {
        String priceText = text(offer, "price");
        Double price = parsePrice(priceText);
        if (price != null) {
            bag.pickPrice(price, 0.9d);
            evidence.add("price", "jsonld", path + ".price", priceText, 0.9d);
        }
        String currency = text(offer, "priceCurrency");
        if (!currency.isBlank()) {
            bag.currency = currency.toUpperCase(Locale.ROOT);
            evidence.add("currency", "jsonld", path + ".priceCurrency", currency, 0.9d);
        }
        collectJsonLdCodes(offer, bag, evidence, path + ".");
    }

    private void collectJsonLdCodes(JsonNode node, ValueBag bag, EvidenceBuilder evidence, String prefix) {
        addCode(node, "gtin", "GTIN", 0.96d, prefix, bag, evidence);
        addCode(node, "gtin8", "GTIN", 0.96d, prefix, bag, evidence);
        addCode(node, "gtin12", "GTIN", 0.96d, prefix, bag, evidence);
        addCode(node, "gtin13", "GTIN", 0.96d, prefix, bag, evidence);
        addCode(node, "gtin14", "GTIN", 0.96d, prefix, bag, evidence);
        addCode(node, "ean", "GTIN", 0.96d, prefix, bag, evidence);
        addCode(node, "sku", "SKU", 0.85d, prefix, bag, evidence);
        addCode(node, "mpn", "MPN", 0.9d, prefix, bag, evidence);
        addCode(node, "productID", "OEM", 0.84d, prefix, bag, evidence);
        addCode(node, "oem", "OEM", 0.9d, prefix, bag, evidence);
    }

    private void addCode(JsonNode node, String field, String type, double confidence, String prefix, ValueBag bag, EvidenceBuilder evidence) {
        String raw = text(node, field);
        if (raw.isBlank()) {
            return;
        }
        String normalized = "GTIN".equals(type) ? raw.replaceAll("[^0-9]", "") : raw.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        ProductCode code = new ProductCode(type, normalized, bag.brand, confidence, "jsonld:" + field);
        if (!code.isUseful()) {
            return;
        }
        bag.putCode(code);
        evidence.add("code", "jsonld", prefix + field, raw, confidence);
    }

    private void collectJsonLdDimensions(JsonNode node, ValueBag bag, EvidenceBuilder evidence, String prefix) {
        Integer length = dim(node, "depth", "length");
        Integer width = dim(node, "width");
        Integer height = dim(node, "height");
        Integer weight = weight(node, "weight");
        if (length != null || width != null || height != null || weight != null) {
            bag.mergeDimensions(new ProductDimensions(length, width, height, weight, "jsonld", 0.94d), evidence, "jsonld", prefix + "dimensions");
        }
    }

    private void collectAdditionalProperty(JsonNode node, ValueBag bag, EvidenceBuilder evidence) {
        JsonNode additional = node.get("additionalProperty");
        if (additional == null || additional.isNull()) {
            return;
        }
        if (additional.isArray()) {
            for (JsonNode entry : additional) {
                collectAdditionalEntry(entry, bag, evidence);
            }
        } else {
            collectAdditionalEntry(additional, bag, evidence);
        }
    }

    private void collectAdditionalEntry(JsonNode entry, ValueBag bag, EvidenceBuilder evidence) {
        if (entry == null || !entry.isObject()) {
            return;
        }
        String name = DatasetTextHeuristics.normalizeForSearch(text(entry, "name", "propertyID"));
        String value = text(entry, "value", "@value");
        if (value.isBlank()) {
            return;
        }
        if (name.contains("altura") || name.contains("height")) {
            Integer mm = dimensionsParser.parseDimensionValue(value);
            if (mm != null) {
                bag.mergeDimensions(new ProductDimensions(null, null, mm, null, "jsonld", 0.92d), evidence, "jsonld", "additionalProperty.height");
            }
            return;
        }
        if (name.contains("largura") || name.contains("width")) {
            Integer mm = dimensionsParser.parseDimensionValue(value);
            if (mm != null) {
                bag.mergeDimensions(new ProductDimensions(null, mm, null, null, "jsonld", 0.92d), evidence, "jsonld", "additionalProperty.width");
            }
            return;
        }
        if (name.contains("comprimento") || name.contains("profundidade") || name.contains("length") || name.contains("depth")) {
            Integer mm = dimensionsParser.parseDimensionValue(value);
            if (mm != null) {
                bag.mergeDimensions(new ProductDimensions(mm, null, null, null, "jsonld", 0.92d), evidence, "jsonld", "additionalProperty.length");
            }
            return;
        }
        if (name.contains("peso") || name.contains("weight")) {
            Integer g = dimensionsParser.parseWeightValue(value);
            if (g != null) {
                bag.mergeDimensions(new ProductDimensions(null, null, null, g, "jsonld", 0.92d), evidence, "jsonld", "additionalProperty.weight");
            }
            return;
        }
        if (name.contains("gtin") || name.contains("ean")) {
            String digits = value.replaceAll("[^0-9]", "");
            if (CodesExtractor.isValidGtin(digits)) {
                bag.putCode(new ProductCode("GTIN", digits, bag.brand, 0.9d, "jsonld:additionalProperty"));
                evidence.add("code", "jsonld", "additionalProperty.gtin", digits, 0.9d);
            }
            return;
        }
        if (name.contains("oem") || name.contains("mpn") || name.contains("sku") || name.contains("codigo")) {
            String type = name.contains("sku") ? "SKU" : (name.contains("mpn") ? "MPN" : "OEM");
            String normalized = value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
            if (normalized.length() >= 5) {
                ProductCode code = new ProductCode(type, normalized, bag.brand, 0.86d, "jsonld:additionalProperty");
                if (code.isUseful()) {
                    bag.putCode(code);
                    evidence.add("code", "jsonld", "additionalProperty." + type.toLowerCase(Locale.ROOT), normalized, 0.86d);
                }
            }
        }
    }

    private void collectMicrodataCode(Element root, String itemProp, String type, double confidence, ValueBag bag, EvidenceBuilder evidence) {
        String raw = firstAttrOrText(root, "[itemprop=" + itemProp + "]", "content");
        if (raw.isBlank()) {
            return;
        }
        String normalized = "GTIN".equals(type) ? raw.replaceAll("[^0-9]", "") : raw.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        ProductCode code = new ProductCode(type, normalized, bag.brand, confidence, "microdata:" + itemProp);
        if (!code.isUseful()) {
            return;
        }
        bag.putCode(code);
        evidence.add("code", "microdata", "itemprop=" + itemProp, raw, confidence);
    }

    private Integer dim(JsonNode node, String... fields) {
        for (String field : fields) {
            Integer value = dimensionsParser.parseDimensionValue(text(node, field));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Integer weight(JsonNode node, String... fields) {
        for (String field : fields) {
            Integer value = dimensionsParser.parseWeightValue(text(node, field));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private void pickTextField(JsonNode node, String field, String attribute, double confidence, ValueBag bag, EvidenceBuilder evidence) {
        String value = text(node, field);
        if (value.isBlank()) {
            return;
        }
        if ("name".equals(attribute)) {
            bag.pickName(value, confidence);
        } else if ("description".equals(attribute)) {
            bag.pickDescription(value, confidence);
        }
        evidence.add(attribute, "jsonld", field, value, confidence);
    }

    private static String extractBrand(JsonNode node) {
        JsonNode brand = node.get("brand");
        if (brand == null || brand.isNull()) {
            brand = node.get("manufacturer");
        }
        if (brand == null || brand.isNull()) {
            return "";
        }
        if (brand.isTextual() || brand.isNumber()) {
            return DatasetTextHeuristics.compactWhitespace(brand.asText(""));
        }
        if (brand.isObject()) {
            return text(brand, "name", "value", "@value");
        }
        return "";
    }

    private static List<String> imagesFromNode(JsonNode node) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        flattenImages(node, out);
        return List.copyOf(out);
    }

    private static void flattenImages(JsonNode node, LinkedHashSet<String> out) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                flattenImages(child, out);
            }
            return;
        }
        if (node.isTextual()) {
            String value = node.asText("").trim();
            if (!value.isBlank()) {
                out.add(value);
            }
            return;
        }
        if (node.isObject()) {
            String value = text(node, "url", "contentUrl", "@id");
            if (!value.isBlank()) {
                out.add(value);
            }
        }
    }

    private static boolean isProductNode(JsonNode node) {
        JsonNode type = node.get("@type");
        if (type == null || type.isNull()) {
            type = node.get("type");
        }
        if (type == null || type.isNull()) {
            return false;
        }
        if (type.isArray()) {
            for (JsonNode child : type) {
                if (isProductType(child.asText(""))) {
                    return true;
                }
            }
            return false;
        }
        return isProductType(type.asText(""));
    }

    private static boolean isProductType(String raw) {
        String normalized = DatasetTextHeuristics.safe(raw).toLowerCase(Locale.ROOT);
        if (normalized.contains("product")) {
            return true;
        }
        for (String token : TYPE_SPLIT.split(normalized)) {
            if (token.contains("product")) {
                return true;
            }
        }
        return false;
    }

    private static void flatten(JsonNode node, List<JsonNode> out) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                flatten(child, out);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }
        JsonNode graph = node.get("@graph");
        if (graph != null && graph.isArray()) {
            flatten(graph, out);
        }
        out.add(node);
    }

    private static String text(JsonNode node, String... fields) {
        if (node == null || fields == null) {
            return "";
        }
        for (String field : fields) {
            JsonNode child = node.get(field);
            if (child == null || child.isNull()) {
                continue;
            }
            if (child.isTextual() || child.isNumber() || child.isBoolean()) {
                String value = child.asText("");
                if (!value.isBlank()) {
                    return DatasetTextHeuristics.compactWhitespace(value);
                }
            }
            if (child.isObject()) {
                String nested = text(child, "name", "value", "@value", "@id");
                if (!nested.isBlank()) {
                    return nested;
                }
            }
        }
        return "";
    }

    private static String attr(Document document, String selector, String attr) {
        Element node = document.selectFirst(selector);
        return node == null ? "" : DatasetTextHeuristics.compactWhitespace(node.attr(attr));
    }

    private static String firstAttrOrText(Element root, String selector, String attr) {
        Element node = root == null ? null : root.selectFirst(selector);
        if (node == null) {
            return "";
        }
        String value = DatasetTextHeuristics.compactWhitespace(node.attr(attr));
        return value.isBlank() ? DatasetTextHeuristics.compactWhitespace(node.text()) : value;
    }

    private static Double parsePrice(String raw) {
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

    private static String stableId(String canonicalUrl, String name, List<ProductCode> codes, ProductDimensions dimensions) {
        StringBuilder seed = new StringBuilder();
        seed.append(DatasetTextHeuristics.safe(canonicalUrl)).append('|');
        seed.append(DatasetTextHeuristics.safe(name).toLowerCase(Locale.ROOT)).append('|');
        if (codes != null) {
            for (ProductCode code : codes) {
                if (code != null) {
                    seed.append(code.key()).append('|');
                }
            }
        }
        if (dimensions != null) {
            seed.append(dimensions.lengthMm()).append('|').append(dimensions.widthMm()).append('|').append(dimensions.heightMm()).append('|').append(dimensions.weightG());
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(seed.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 12 && i < hash.length; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return "prod_" + hex;
        } catch (Exception e) {
            return "prod_" + Math.abs(seed.toString().hashCode());
        }
    }

    private static double confidenceScore(String name, String brand, List<ProductCode> codes, ProductDimensions dimensions, int evidenceSources, boolean highJsonLd) {
        double score = 0.1d;
        if (name != null && !name.isBlank()) {
            score += 0.18d;
        }
        if (brand != null && !brand.isBlank()) {
            score += 0.15d;
        }
        boolean usefulCode = false;
        if (codes != null) {
            for (ProductCode code : codes) {
                if (code != null && code.isUseful()) {
                    usefulCode = true;
                    break;
                }
            }
        }
        if (usefulCode) {
            score += 0.25d;
        }
        if (dimensions != null && dimensions.isThreeDimensional()) {
            score += 0.2d;
        }
        if (dimensions != null && dimensions.isComplete()) {
            score += 0.05d;
        }
        score += Math.min(0.12d, evidenceSources * 0.04d);
        if (highJsonLd) {
            score += 0.1d;
        }
        return Math.round(Math.max(0d, Math.min(1d, score)) * 1000d) / 1000d;
    }

    private ProductEntity emptyEntity(String sourceUrl, String canonicalUrl) {
        return new ProductEntity(
                stableId(canonicalUrl, "", List.of(), ProductDimensions.empty()),
                sourceUrl,
                canonicalUrl,
                "",
                "",
                "",
                null,
                "",
                List.of(),
                List.of(),
                ProductDimensions.empty(),
                List.of(),
                false,
                0d
        );
    }

    private static final class ValueBag {
        private String name = "";
        private double nameConfidence = 0d;
        private String brand = "";
        private double brandConfidence = 0d;
        private String description = "";
        private double descriptionConfidence = 0d;
        private Double price = null;
        private double priceConfidence = 0d;
        private String currency = "";
        private ProductDimensions dimensions = ProductDimensions.empty();
        private final LinkedHashMap<String, ProductCode> codes = new LinkedHashMap<>();
        private final LinkedHashSet<String> images = new LinkedHashSet<>();

        private void pickName(String value, double confidence) {
            String normalized = DatasetTextHeuristics.compactWhitespace(value);
            if (!normalized.isBlank() && (name.isBlank() || confidence > nameConfidence || normalized.length() > name.length() + 8)) {
                name = normalized;
                nameConfidence = confidence;
            }
        }

        private void pickBrand(String value, double confidence) {
            String normalized = DatasetTextHeuristics.compactWhitespace(value).toUpperCase(Locale.ROOT);
            if (!normalized.isBlank() && (brand.isBlank() || confidence > brandConfidence)) {
                brand = normalized;
                brandConfidence = confidence;
            }
        }

        private void pickDescription(String value, double confidence) {
            String normalized = DatasetTextHeuristics.compactWhitespace(value);
            if (!normalized.isBlank() && (description.isBlank() || confidence > descriptionConfidence || normalized.length() > description.length() + 20)) {
                description = normalized;
                descriptionConfidence = confidence;
            }
        }

        private void pickPrice(Double value, double confidence) {
            if (value != null && value > 0d && (price == null || confidence > priceConfidence)) {
                price = value;
                priceConfidence = confidence;
            }
        }

        private void putCode(ProductCode code) {
            if (code == null || !code.isUseful()) {
                return;
            }
            ProductCode current = codes.get(code.key());
            if (current == null || code.confidence() >= current.confidence()) {
                codes.put(code.key(), code);
            }
        }

        private void mergeDimensions(ProductDimensions candidate, EvidenceBuilder evidence, String source, String field) {
            if (candidate == null || !candidate.hasAnyValue()) {
                return;
            }
            ProductDimensions current = dimensions == null ? ProductDimensions.empty() : dimensions;
            Integer length = choose(current.lengthMm(), candidate.lengthMm(), current.confidence(), candidate.confidence());
            Integer width = choose(current.widthMm(), candidate.widthMm(), current.confidence(), candidate.confidence());
            Integer height = choose(current.heightMm(), candidate.heightMm(), current.confidence(), candidate.confidence());
            Integer weight = choose(current.weightG(), candidate.weightG(), current.confidence(), candidate.confidence());
            String src = candidate.source() == null || candidate.source().isBlank() ? current.source() : candidate.source();
            double confidence = Math.max(current.confidence(), candidate.confidence());
            dimensions = new ProductDimensions(length, width, height, weight, src, confidence);
            if (candidate.lengthMm() != null) {
                evidence.add("dimension", source, field + ".lengthMm", String.valueOf(candidate.lengthMm()), candidate.confidence());
            }
            if (candidate.widthMm() != null) {
                evidence.add("dimension", source, field + ".widthMm", String.valueOf(candidate.widthMm()), candidate.confidence());
            }
            if (candidate.heightMm() != null) {
                evidence.add("dimension", source, field + ".heightMm", String.valueOf(candidate.heightMm()), candidate.confidence());
            }
            if (candidate.weightG() != null) {
                evidence.add("dimension", source, field + ".weightG", String.valueOf(candidate.weightG()), candidate.confidence());
            }
        }

        private static Integer choose(Integer current, Integer candidate, double currentConfidence, double candidateConfidence) {
            if (candidate == null) {
                return current;
            }
            if (current == null) {
                return candidate;
            }
            return candidateConfidence >= currentConfidence ? candidate : current;
        }
    }
}
