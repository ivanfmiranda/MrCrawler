package tools.dataset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DatasetFilterRunner {
    private DatasetFilterRunner() {
    }

    public static void main(String[] args) throws Exception {
        DatasetCliArgs cli = DatasetCliArgs.parse(args);
        Path input = cli.requirePath("input");
        Path output = cli.requirePath("out");
        Path reportPath = cli.getPath("report", defaultReportPath(output));

        ObjectMapper mapper = new ObjectMapper();
        ContentTypeClassifier classifier = new ContentTypeClassifier();
        TemplateNoiseFilter filter = new TemplateNoiseFilter(
                cli.getInt("placeholder-threshold", 3),
                cli.getDouble("placeholder-density-threshold", 0.08d),
                cli.getDouble("semantic-dedupe-threshold", 0.88d)
        );

        long totalLines = 0L;
        long keptLines = 0L;
        long removedLines = 0L;
        long invalidLines = 0L;
        Map<String, Long> removedByReason = new LinkedHashMap<>();
        List<Map<String, Object>> removedSamples = new ArrayList<>();

        Path outputParent = output.getParent();
        if (outputParent != null) {
            Files.createDirectories(outputParent);
        }

        try (BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8);
             BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                totalLines++;
                JsonNode parsed;
                try {
                    parsed = mapper.readTree(line);
                } catch (Exception e) {
                    invalidLines++;
                    removedLines++;
                    removedByReason.merge("invalid_json", 1L, Long::sum);
                    continue;
                }
                if (!(parsed instanceof ObjectNode row)) {
                    invalidLines++;
                    removedLines++;
                    removedByReason.merge("invalid_json", 1L, Long::sum);
                    continue;
                }

                ContentType contentType = readContentType(row.path("contentType").asText(""));
                if (contentType == ContentType.UNKNOWN) {
                    contentType = classifier.classify(row);
                    row.put("contentType", contentType.name());
                }

                TemplateNoiseFilter.Decision decision = filter.decide(row, contentType);
                if (!decision.keep()) {
                    removedLines++;
                    removedByReason.merge(decision.reason(), 1L, Long::sum);
                    if (removedSamples.size() < 50) {
                        removedSamples.add(Map.of(
                                "reason", decision.reason(),
                                "url", row.path("url").asText(""),
                                "preview", DatasetTextHeuristics.preview(row.path("chunk").asText(""), 200)
                        ));
                    }
                    continue;
                }

                writer.write(mapper.writeValueAsString(row));
                writer.newLine();
                keptLines++;
            }
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generatedAt", Instant.now().toString());
        report.put("inputPath", input.toString());
        report.put("outputPath", output.toString());
        report.put("totalLines", totalLines);
        report.put("keptLines", keptLines);
        report.put("removedLines", removedLines);
        report.put("invalidLines", invalidLines);
        report.put("removedRate", totalLines == 0 ? 0d : removedLines / (double) totalLines);
        report.put("removedByReason", removedByReason);
        report.put("samples", removedSamples);

        Path reportParent = reportPath.getParent();
        if (reportParent != null) {
            Files.createDirectories(reportParent);
        }
        Files.write(reportPath, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(report));

        System.out.println("output: " + output);
        System.out.println("report: " + reportPath);
        System.out.printf(
                "total=%d kept=%d removed=%d invalid=%d%n",
                totalLines,
                keptLines,
                removedLines,
                invalidLines
        );
    }

    private static Path defaultReportPath(Path output) {
        String file = output.getFileName() == null ? "dataset" : output.getFileName().toString();
        String stem = file.endsWith(".jsonl") ? file.substring(0, file.length() - 6) : file;
        Path parent = output.getParent();
        if (parent == null) {
            return Path.of(stem + ".filter-report.json");
        }
        return parent.resolve(stem + ".filter-report.json");
    }

    private static ContentType readContentType(String raw) {
        if (raw == null || raw.isBlank()) {
            return ContentType.UNKNOWN;
        }
        try {
            return ContentType.valueOf(raw.trim().toUpperCase());
        } catch (Exception ignored) {
            return ContentType.UNKNOWN;
        }
    }
}
