package tools.dataset.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import tools.dataset.ContentType;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class GoldenSetLoader {
    private static final String DEFAULT_SCHEMA_FILE = "golden-set.schema.json";
    private final ObjectMapper mapper;

    public GoldenSetLoader() {
        this(new ObjectMapper());
    }

    public GoldenSetLoader(ObjectMapper mapper) {
        this.mapper = mapper == null ? new ObjectMapper() : mapper;
    }

    public List<GoldenExample> load(Path goldenJsonlPath) throws Exception {
        Path schema = resolveSchemaPath(goldenJsonlPath, null);
        return load(goldenJsonlPath, schema);
    }

    public List<GoldenExample> load(Path goldenJsonlPath, Path schemaPath) throws Exception {
        if (goldenJsonlPath == null) {
            throw new IllegalArgumentException("Golden file path is required.");
        }
        if (!Files.exists(goldenJsonlPath)) {
            throw new IllegalArgumentException("Golden file not found: " + goldenJsonlPath);
        }
        Path resolvedSchema = resolveSchemaPath(goldenJsonlPath, schemaPath);
        if (!Files.exists(resolvedSchema)) {
            throw new IllegalArgumentException("Golden schema file not found: " + resolvedSchema);
        }
        SchemaRules schemaRules = parseSchemaRules(resolvedSchema);

        List<GoldenExample> out = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        try (BufferedReader reader = Files.newBufferedReader(goldenJsonlPath, StandardCharsets.UTF_8)) {
            String line;
            int lineNo = 0;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                if (line.isBlank()) {
                    continue;
                }
                JsonNode root;
                try {
                    root = mapper.readTree(line);
                } catch (Exception e) {
                    throw new IllegalArgumentException("Invalid JSON on golden line " + lineNo + ": " + e.getMessage(), e);
                }

                String id = requiredText(root, "id", lineNo);
                if (!ids.add(id)) {
                    throw new IllegalArgumentException("Duplicate golden id on line " + lineNo + ": " + id);
                }

                JsonNode expectedNode = root.path("expected");
                if (!expectedNode.isObject()) {
                    throw new IllegalArgumentException("Missing or invalid expected object on line " + lineNo);
                }

                String brand = nullableText(expectedNode.get("brand"), lineNo, "brand");
                Integer yearStart = nullableInteger(expectedNode.get("yearStart"), lineNo, "yearStart");
                Integer yearEnd = nullableInteger(expectedNode.get("yearEnd"), lineNo, "yearEnd");
                if (yearStart != null && yearEnd != null && yearStart > yearEnd) {
                    throw new IllegalArgumentException("Invalid year range on line " + lineNo + ": yearStart > yearEnd");
                }
                String partKeyword = nullableText(expectedNode.get("partKeyword"), lineNo, "partKeyword");
                List<String> partKeywords = nullableStringArray(expectedNode.get("partKeywords"), lineNo, "partKeywords");
                List<String> forbidBrands = nullableStringArray(expectedNode.get("forbidBrands"), lineNo, "forbidBrands");

                String contentTypeRaw = requiredText(expectedNode, "contentType", lineNo);
                String contentTypeNorm = contentTypeRaw.trim().toUpperCase(Locale.ROOT);
                if (!schemaRules.allowedContentTypes.contains(contentTypeNorm)) {
                    throw new IllegalArgumentException("contentType not allowed by schema on line " + lineNo + ": " + contentTypeRaw);
                }
                ContentType contentType;
                try {
                    contentType = ContentType.valueOf(contentTypeNorm);
                } catch (Exception e) {
                    throw new IllegalArgumentException("Unknown contentType on line " + lineNo + ": " + contentTypeRaw, e);
                }

                out.add(new GoldenExample(
                        id,
                        new GoldenExample.ExpectedFields(
                                brand,
                                yearStart,
                                yearEnd,
                                partKeyword,
                                partKeywords,
                                forbidBrands,
                                contentType
                        )
                ));
            }
        }
        return List.copyOf(out);
    }

    private SchemaRules parseSchemaRules(Path schemaPath) throws Exception {
        JsonNode schema = mapper.readTree(Files.readAllBytes(schemaPath));
        JsonNode enumNode = schema.path("properties")
                .path("expected")
                .path("properties")
                .path("contentType")
                .path("enum");
        Set<String> allowed = new LinkedHashSet<>();
        if (enumNode instanceof ArrayNode array) {
            for (JsonNode node : array) {
                String value = node.asText("");
                if (value == null || value.isBlank()) {
                    continue;
                }
                allowed.add(value.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (allowed.isEmpty()) {
            allowed.add("PRODUCT");
            allowed.add("CATEGORY");
            allowed.add("NAV");
            allowed.add("FOOTER");
            allowed.add("LEGAL");
            allowed.add("NOISE");
            allowed.add("UNKNOWN");
        }
        return new SchemaRules(Set.copyOf(allowed));
    }

    private static String requiredText(JsonNode node, String field, int lineNo) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) {
            throw new IllegalArgumentException("Missing required field '" + field + "' on line " + lineNo);
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException("Field '" + field + "' must be string on line " + lineNo);
        }
        String text = value.asText("").trim();
        if (text.isBlank()) {
            throw new IllegalArgumentException("Field '" + field + "' must be non-blank on line " + lineNo);
        }
        return text;
    }

    private static String nullableText(JsonNode value, int lineNo, String field) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException("Field '" + field + "' must be string|null on line " + lineNo);
        }
        String text = value.asText("").trim();
        return text.isBlank() ? null : text;
    }

    private static Integer nullableInteger(JsonNode value, int lineNo, String field) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isInt() && !value.isLong()) {
            throw new IllegalArgumentException("Field '" + field + "' must be int|null on line " + lineNo);
        }
        return value.asInt();
    }

    private static List<String> nullableStringArray(JsonNode value, int lineNo, String field) {
        if (value == null || value.isNull()) {
            return List.of();
        }
        if (!value.isArray()) {
            throw new IllegalArgumentException("Field '" + field + "' must be string[]|null on line " + lineNo);
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (JsonNode node : value) {
            if (node == null || node.isNull()) {
                continue;
            }
            if (!node.isTextual()) {
                throw new IllegalArgumentException("Field '" + field + "' must contain strings only on line " + lineNo);
            }
            String text = node.asText("").trim();
            if (text.isBlank()) {
                continue;
            }
            out.add(text);
        }
        return List.copyOf(out);
    }

    private static Path resolveSchemaPath(Path goldenPath, Path explicitSchema) {
        if (explicitSchema != null) {
            return explicitSchema;
        }
        Path parent = goldenPath == null ? null : goldenPath.getParent();
        if (parent != null) {
            return parent.resolve(DEFAULT_SCHEMA_FILE);
        }
        return Path.of("datasets", "golden", DEFAULT_SCHEMA_FILE);
    }

    private record SchemaRules(Set<String> allowedContentTypes) {
    }
}
