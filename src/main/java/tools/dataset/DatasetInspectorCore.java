package tools.dataset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class DatasetInspectorCore {
    private final ObjectMapper mapper;

    public DatasetInspectorCore() {
        this(new ObjectMapper());
    }

    public DatasetInspectorCore(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public InspectionReport inspect(Path input) throws IOException {
        if (input == null) {
            throw new IllegalArgumentException("Input path is required.");
        }
        if (!Files.exists(input)) {
            throw new IllegalArgumentException("Input file not found: " + input);
        }

        long totalLines = 0L;
        long parsedLines = 0L;
        long invalidLines = 0L;
        long suspiciousChunks = 0L;
        long minChunkLength = Long.MAX_VALUE;
        long maxChunkLength = 0L;
        long totalChunkLength = 0L;
        boolean termsFieldObserved = false;

        Set<String> uniqueUrls = new LinkedHashSet<>();
        Map<String, Long> chunkLengthDistribution = new LinkedHashMap<>();
        Map<String, Long> fieldPresence = new LinkedHashMap<>();
        Map<String, Long> termFrequency = new LinkedHashMap<>();
        Map<String, Long> tokenFrequency = new LinkedHashMap<>();
        Map<String, Long> suspiciousReasons = new LinkedHashMap<>();
        List<Map<String, Object>> suspiciousSamples = new ArrayList<>();
        List<Map<String, Object>> invalidSamples = new ArrayList<>();

        try (BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                totalLines++;
                JsonNode parsed;
                try {
                    parsed = mapper.readTree(line);
                } catch (Exception e) {
                    invalidLines++;
                    if (invalidSamples.size() < 20) {
                        invalidSamples.add(Map.of(
                                "line", totalLines,
                                "preview", DatasetTextHeuristics.preview(line, 180)
                        ));
                    }
                    continue;
                }

                if (!(parsed instanceof ObjectNode row)) {
                    invalidLines++;
                    continue;
                }
                parsedLines++;

                row.fieldNames().forEachRemaining(field ->
                        fieldPresence.merge(field, 1L, Long::sum)
                );

                String url = row.path("url").asText("");
                if (!url.isBlank()) {
                    uniqueUrls.add(url);
                }

                String chunk = row.path("chunk").asText("");
                int chunkLength = DatasetTextHeuristics.compactWhitespace(chunk).length();
                totalChunkLength += chunkLength;
                minChunkLength = Math.min(minChunkLength, chunkLength);
                maxChunkLength = Math.max(maxChunkLength, chunkLength);
                chunkLengthDistribution.merge(chunkLengthBucket(chunkLength), 1L, Long::sum);

                JsonNode termsNode = row.get("terms");
                if (termsNode != null && termsNode.isArray()) {
                    termsFieldObserved = true;
                    for (JsonNode term : termsNode) {
                        String value = DatasetTextHeuristics.normalizeForSearch(term.asText(""));
                        if (value.isBlank()) {
                            continue;
                        }
                        termFrequency.merge(value, 1L, Long::sum);
                    }
                }

                for (String token : DatasetTextHeuristics.tokenizeForFrequency(chunk)) {
                    tokenFrequency.merge(token, 1L, Long::sum);
                }

                List<String> reasons = DatasetTextHeuristics.suspiciousReasons(chunk);
                if (!reasons.isEmpty()) {
                    suspiciousChunks++;
                    for (String reason : reasons) {
                        suspiciousReasons.merge(reason, 1L, Long::sum);
                    }
                    if (suspiciousSamples.size() < 50) {
                        suspiciousSamples.add(Map.of(
                                "url", url,
                                "reasons", reasons,
                                "preview", DatasetTextHeuristics.preview(chunk, 220)
                        ));
                    }
                }
            }
        }

        double averageChunkLength = parsedLines == 0 ? 0d : totalChunkLength / (double) parsedLines;
        double suspiciousRate = parsedLines == 0 ? 0d : suspiciousChunks / (double) parsedLines;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("generatedAt", Instant.now().toString());
        payload.put("inputPath", input.toString());
        payload.put("totalLines", totalLines);
        payload.put("parsedLines", parsedLines);
        payload.put("invalidLines", invalidLines);
        payload.put("uniqueUrls", uniqueUrls.size());
        payload.put("chunkLength", Map.of(
                "min", parsedLines == 0 ? 0 : minChunkLength,
                "max", maxChunkLength,
                "avg", averageChunkLength
        ));
        payload.put("chunkLengthDistribution", sortByBucketOrder(chunkLengthDistribution));
        payload.put("topFieldsPresent", topEntries(fieldPresence, 40));
        payload.put("topTerms", termsFieldObserved ? topEntries(termFrequency, 60) : Map.of());
        payload.put("topTokens", topEntries(tokenFrequency, 60));
        payload.put("suspicious", Map.of(
                "chunks", suspiciousChunks,
                "rate", suspiciousRate,
                "byReason", topEntries(suspiciousReasons, 20),
                "samples", suspiciousSamples
        ));
        payload.put("invalidSamples", invalidSamples);

        return new InspectionReport(
                totalLines,
                parsedLines,
                invalidLines,
                uniqueUrls.size(),
                suspiciousChunks,
                payload
        );
    }

    public void writeReport(Path output, InspectionReport report) throws IOException {
        if (output == null || report == null) {
            return;
        }
        Path parent = output.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        byte[] json = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(report.payload());
        Files.write(output, json);
    }

    private static String chunkLengthBucket(int length) {
        if (length < 120) {
            return "0-119";
        }
        if (length < 240) {
            return "120-239";
        }
        if (length < 400) {
            return "240-399";
        }
        if (length < 800) {
            return "400-799";
        }
        if (length < 1200) {
            return "800-1199";
        }
        return "1200+";
    }

    private static Map<String, Long> topEntries(Map<String, Long> input, int limit) {
        if (input == null || input.isEmpty() || limit <= 0) {
            return Map.of();
        }
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(input.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey()));
        Map<String, Long> out = new LinkedHashMap<>();
        int max = Math.min(limit, sorted.size());
        for (int i = 0; i < max; i++) {
            Map.Entry<String, Long> entry = sorted.get(i);
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static Map<String, Long> sortByBucketOrder(Map<String, Long> input) {
        List<String> order = List.of("0-119", "120-239", "240-399", "400-799", "800-1199", "1200+");
        Map<String, Long> out = new LinkedHashMap<>();
        for (String key : order) {
            out.put(key, input.getOrDefault(key, 0L));
        }
        for (Map.Entry<String, Long> entry : input.entrySet()) {
            if (!out.containsKey(entry.getKey())) {
                out.put(entry.getKey(), entry.getValue());
            }
        }
        return out;
    }

    public static String humanSummary(InspectionReport report) {
        if (report == null) {
            return "No report generated.";
        }
        return String.format(
                Locale.ROOT,
                "lines=%d parsed=%d invalid=%d uniqueUrls=%d suspicious=%d (%.2f%%)",
                report.totalLines(),
                report.parsedLines(),
                report.invalidLines(),
                report.uniqueUrls(),
                report.suspiciousChunks(),
                report.parsedLines() == 0 ? 0d : (report.suspiciousChunks() * 100d / report.parsedLines())
        );
    }

    public record InspectionReport(
            long totalLines,
            long parsedLines,
            long invalidLines,
            long uniqueUrls,
            long suspiciousChunks,
            Map<String, Object> payload
    ) {
    }
}
