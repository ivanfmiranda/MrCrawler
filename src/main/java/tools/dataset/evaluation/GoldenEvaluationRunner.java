package tools.dataset.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import tools.dataset.DatasetCliArgs;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class GoldenEvaluationRunner {
    private GoldenEvaluationRunner() {
    }

    public static void main(String[] args) throws Exception {
        DatasetCliArgs cli = DatasetCliArgs.parse(args);
        Path datasetPath = cli.requirePath("dataset");
        Path goldenPath = cli.requirePath("golden");
        Path outDir = cli.getPath("out", Path.of("reports"));
        Path schemaPath = cli.getPath("schema", null);

        Double minF1Brand = cli.has("min-f1-brand") ? cli.getDouble("min-f1-brand", 0.70d) : null;
        Double maxFprBrand = cli.has("max-fpr-brand") ? cli.getDouble("max-fpr-brand", 0.35d) : null;
        Double minAccuracyContentType = cli.has("min-accuracy-content-type")
                ? cli.getDouble("min-accuracy-content-type", 0.85d)
                : null;
        Double minCoverage = cli.has("min-coverage") ? cli.getDouble("min-coverage", 0.90d) : null;

        ObjectMapper mapper = new ObjectMapper();
        List<GoldenExample> golden = new GoldenSetLoader(mapper).load(goldenPath, schemaPath);
        Map<String, JsonNode> datasetRowsById = loadDatasetRowsById(datasetPath, mapper);
        int datasetVersion = inferDatasetVersion(datasetRowsById, datasetPath);
        String configHash = resolvePipelineConfigHash(datasetPath, mapper);

        ExtractionEvaluator evaluator = new ExtractionEvaluator();
        ExtractionEvaluator.EvaluationSummary summary = evaluator.evaluate(golden, datasetRowsById);
        Path reportPath = new GoldenEvaluationReportWriter(mapper).write(
                outDir,
                datasetVersion,
                configHash,
                datasetPath,
                goldenPath,
                summary
        );

        EvaluationMetrics metrics = summary.metrics();
        System.out.println("report: " + reportPath);
        System.out.printf(
                Locale.ROOT,
                "evaluated=%d matched=%d missing=%d coverage=%.4f f1Brand=%.4f fprBrand=%.4f accContentType=%.4f%n",
                summary.goldenExamples(),
                summary.matchedExamples(),
                summary.missingExamples(),
                metrics.coverage(),
                metrics.f1Brand(),
                metrics.falsePositiveRateBrand(),
                metrics.accuracyContentType()
        );

        List<String> failures = new java.util.ArrayList<>();
        if (minF1Brand != null && metrics.f1Brand() < minF1Brand) {
            failures.add("min_f1_brand");
        }
        if (maxFprBrand != null && metrics.falsePositiveRateBrand() > maxFprBrand) {
            failures.add("max_fpr_brand");
        }
        if (minAccuracyContentType != null && metrics.accuracyContentType() < minAccuracyContentType) {
            failures.add("min_accuracy_content_type");
        }
        if (minCoverage != null && metrics.coverage() < minCoverage) {
            failures.add("min_coverage");
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException("Golden evaluation threshold failed: " + String.join(", ", failures));
        }
    }

    public static Map<String, JsonNode> loadDatasetRowsById(Path datasetPath, ObjectMapper mapper) throws Exception {
        if (datasetPath == null) {
            throw new IllegalArgumentException("Dataset path is required.");
        }
        if (!Files.exists(datasetPath)) {
            throw new IllegalArgumentException("Dataset file not found: " + datasetPath);
        }
        Map<String, JsonNode> rows = new LinkedHashMap<>();
        try (BufferedReader reader = Files.newBufferedReader(datasetPath, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode row;
                try {
                    row = mapper.readTree(line);
                } catch (Exception ignored) {
                    continue;
                }
                String id = row.path("id").asText("");
                if (id == null || id.isBlank()) {
                    continue;
                }
                rows.put(id, row);
            }
        }
        return rows;
    }

    public static int inferDatasetVersion(Map<String, JsonNode> rowsById, Path datasetPath) {
        if (rowsById != null && !rowsById.isEmpty()) {
            for (JsonNode row : rowsById.values()) {
                int value = row.path("datasetVersion").asInt(0);
                if (value > 0) {
                    return value;
                }
            }
        }
        if (datasetPath != null && datasetPath.getFileName() != null) {
            String fileName = datasetPath.getFileName().toString();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i).*v(\\d+)\\.jsonl$").matcher(fileName);
            if (m.matches()) {
                try {
                    return Integer.parseInt(m.group(1));
                } catch (Exception ignored) {
                }
            }
        }
        return 0;
    }

    public static String resolvePipelineConfigHash(Path datasetPath, ObjectMapper mapper) {
        if (datasetPath == null) {
            return "";
        }
        String file = datasetPath.getFileName() == null ? "" : datasetPath.getFileName().toString();
        String stem = file.endsWith(".jsonl") ? file.substring(0, file.length() - 6) : file;
        Path manifest = datasetPath.resolveSibling(stem + ".manifest.json");
        if (!Files.exists(manifest)) {
            return "";
        }
        try {
            JsonNode root = mapper.readTree(Files.readAllBytes(manifest));
            return root.path("hashes").path("configHash").asText("");
        } catch (Exception ignored) {
            return "";
        }
    }
}
