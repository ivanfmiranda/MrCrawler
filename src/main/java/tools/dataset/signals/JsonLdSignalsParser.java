package tools.dataset.signals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class JsonLdSignalsParser {
    private static final Pattern JSONLD_SCRIPT_PATTERN = Pattern.compile(
            "(?is)<script[^>]*type\\s*=\\s*['\\\"]application/ld\\+json['\\\"][^>]*>(.*?)</script>"
    );
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonLdSignalsParser() {
    }

    static List<JsonNode> parse(String text) {
        String source = DatasetTextHeuristics.safe(text);
        if (source.isBlank()) {
            return List.of();
        }

        List<String> fragments = new ArrayList<>();
        Matcher scripts = JSONLD_SCRIPT_PATTERN.matcher(source);
        while (scripts.find()) {
            String raw = scripts.group(1);
            if (raw != null && !raw.isBlank()) {
                fragments.add(raw.trim());
            }
        }
        if (fragments.isEmpty() && looksLikeJson(source)) {
            fragments.add(source.trim());
        }

        List<JsonNode> out = new ArrayList<>();
        for (String fragment : fragments) {
            try {
                JsonNode node = MAPPER.readTree(fragment);
                flatten(node, out);
            } catch (Exception ignored) {
            }
        }
        return List.copyOf(out);
    }

    static List<JsonNode> productLikeNodes(List<JsonNode> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return List.of();
        }
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode node : nodes) {
            if (node == null || !node.isObject()) {
                continue;
            }
            if (isProductLike(node)) {
                out.add(node);
            }
        }
        if (!out.isEmpty()) {
            return List.copyOf(out);
        }
        return List.copyOf(nodes);
    }

    static String textValue(JsonNode node, String... keys) {
        if (node == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key == null || key.isBlank()) {
                continue;
            }
            JsonNode value = node.get(key);
            if (value == null || value.isNull()) {
                continue;
            }
            if (value.isTextual() || value.isNumber() || value.isBoolean()) {
                String text = value.asText("");
                if (!text.isBlank()) {
                    return text.trim();
                }
            } else if (value.isObject()) {
                String nested = textValue(value, "name", "value", "@value");
                if (nested != null && !nested.isBlank()) {
                    return nested;
                }
            }
        }
        return null;
    }

    static List<PropertyValue> additionalProperties(JsonNode node) {
        if (node == null || !node.isObject()) {
            return List.of();
        }
        JsonNode value = node.get("additionalProperty");
        if (value == null || value.isNull()) {
            return List.of();
        }
        List<PropertyValue> out = new ArrayList<>();
        if (value.isArray()) {
            for (JsonNode item : value) {
                PropertyValue parsed = toPropertyValue(item);
                if (parsed != null) {
                    out.add(parsed);
                }
            }
            return List.copyOf(out);
        }
        PropertyValue parsed = toPropertyValue(value);
        if (parsed != null) {
            out.add(parsed);
        }
        return List.copyOf(out);
    }

    static String normalizeBrandFromJsonLd(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode brandNode = node.get("brand");
        if (brandNode == null || brandNode.isNull()) {
            return null;
        }
        if (brandNode.isTextual() || brandNode.isNumber()) {
            String text = brandNode.asText("").trim();
            return text.isBlank() ? null : text;
        }
        if (brandNode.isObject()) {
            String name = textValue(brandNode, "name", "@value");
            return name == null || name.isBlank() ? null : name;
        }
        return null;
    }

    private static PropertyValue toPropertyValue(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String name = textValue(node, "name", "propertyID");
        String value = textValue(node, "value", "@value");
        if ((name == null || name.isBlank()) && (value == null || value.isBlank())) {
            return null;
        }
        return new PropertyValue(name == null ? "" : name.trim(), value == null ? "" : value.trim());
    }

    private static boolean isProductLike(JsonNode node) {
        String typeValue = textValue(node, "@type", "type");
        if (typeValue == null || typeValue.isBlank()) {
            return false;
        }
        String normalized = typeValue.toLowerCase(Locale.ROOT);
        if (normalized.contains("product")) {
            return true;
        }
        if (normalized.contains(",")) {
            String[] parts = normalized.split(",");
            for (String part : parts) {
                if (part.trim().contains("product")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void flatten(JsonNode node, List<JsonNode> out) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                flatten(item, out);
            }
            return;
        }
        if (node.isObject()) {
            JsonNode graph = node.get("@graph");
            if (graph != null && graph.isArray()) {
                flatten(graph, out);
            }
            out.add(node);
        }
    }

    private static boolean looksLikeJson(String text) {
        String source = DatasetTextHeuristics.safe(text).trim();
        if (source.isBlank()) {
            return false;
        }
        if ((source.startsWith("{") && source.endsWith("}")) || (source.startsWith("[") && source.endsWith("]"))) {
            return true;
        }
        String normalized = source.toLowerCase(Locale.ROOT);
        return normalized.contains("\"@type\"")
                || normalized.contains("\"gtin\"")
                || normalized.contains("\"mpn\"")
                || normalized.contains("\"sku\"");
    }

    record PropertyValue(String name, String value) {
    }
}
