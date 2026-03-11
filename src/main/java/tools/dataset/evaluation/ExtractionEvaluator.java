package tools.dataset.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import tools.dataset.ContentType;
import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ExtractionEvaluator {

    public EvaluationSummary evaluate(List<GoldenExample> goldenExamples, Map<String, JsonNode> datasetRowsById) {
        List<GoldenExample> golden = goldenExamples == null ? List.of() : goldenExamples;
        Map<String, JsonNode> rows = datasetRowsById == null ? Map.of() : datasetRowsById;

        FieldCounts brand = new FieldCounts();
        FieldCounts year = new FieldCounts();
        FieldCounts part = new FieldCounts();

        int contentTypeCorrect = 0;
        int contentTypeTotal = 0;
        int matched = 0;
        List<String> missingIds = new ArrayList<>();

        for (GoldenExample example : golden) {
            if (example == null) {
                continue;
            }
            JsonNode row = rows.get(example.id());
            GoldenExample.ExpectedFields expected = example.expected();
            if (row == null || row.isMissingNode()) {
                missingIds.add(example.id());
                if (expected.expectsBrand()) {
                    brand.fn++;
                }
                if (expected.expectsYearRange()) {
                    year.fn++;
                }
                if (expected.expectsPartKeyword()) {
                    part.fn++;
                }
                contentTypeTotal++;
                continue;
            }
            matched++;

            Set<String> predictedBrands = extractPredictedBrandSet(row.path("signals"));
            Set<Integer> predictedYears = extractYearSet(row.path("signals").path("yearsDetected"));
            Set<String> predictedParts = extractLowerSet(row.path("signals").path("partKeywords"));
            ContentType predictedContentType = parseContentType(row.path("contentType").asText("UNKNOWN"));

            evaluateBrand(expected, predictedBrands, brand);
            evaluateYear(expected, predictedYears, year);
            evaluatePart(expected, predictedParts, part);

            contentTypeTotal++;
            if (predictedContentType == expected.contentType()) {
                contentTypeCorrect++;
            }
        }

        EvaluationMetrics metrics = new EvaluationMetrics(
                precision(brand),
                recall(brand),
                f1(brand),
                falsePositiveRate(brand),
                precision(year),
                recall(year),
                f1(year),
                precision(part),
                recall(part),
                f1(part),
                safeRate(contentTypeCorrect, contentTypeTotal),
                safeRate(matched, golden.size())
        );

        Map<String, Object> counters = new LinkedHashMap<>();
        counters.put("brand", brand.toMap());
        counters.put("year", year.toMap());
        counters.put("partKeyword", part.toMap());
        counters.put("contentType", Map.of(
                "correct", contentTypeCorrect,
                "total", contentTypeTotal
        ));

        return new EvaluationSummary(
                golden.size(),
                matched,
                golden.size() - matched,
                List.copyOf(missingIds),
                metrics,
                counters
        );
    }

    private static void evaluateBrand(GoldenExample.ExpectedFields expected, Set<String> predictedBrands, FieldCounts counts) {
        String expectedBrand = normalize(expected.brand());
        Set<String> forbiddenBrands = normalizePartSet(expected.forbidBrands());
        boolean expectedPositive = expectedBrand != null;
        boolean predictedPositive = predictedBrands != null && !predictedBrands.isEmpty();
        boolean matched = expectedPositive && predictedBrands.contains(expectedBrand);
        boolean forbiddenHit = !forbiddenBrands.isEmpty() && intersects(predictedBrands, forbiddenBrands);

        if (expectedPositive) {
            if (matched) {
                counts.tp++;
            } else {
                counts.fn++;
                if (predictedPositive) {
                    counts.fp++;
                }
            }
            return;
        }
        if (forbiddenHit) {
            counts.extra.merge("forbiddenHits", 1, Integer::sum);
        }
        if (predictedPositive) {
            counts.fp++;
            return;
        }
        counts.tn++;
    }

    private static void evaluateYear(GoldenExample.ExpectedFields expected, Set<Integer> predictedYears, FieldCounts counts) {
        Integer start = expected.yearStart();
        Integer end = expected.yearEnd();
        boolean expectedPositive = start != null || end != null;
        boolean predictedPositive = predictedYears != null && !predictedYears.isEmpty();
        if (!expectedPositive) {
            if (predictedPositive) {
                counts.fp++;
                return;
            }
            counts.tn++;
            return;
        }
        int rangeStart = start == null ? end : start;
        int rangeEnd = end == null ? start : end;
        boolean overlap = false;
        if (predictedYears != null) {
            for (Integer year : predictedYears) {
                if (year == null) {
                    continue;
                }
                if (year >= rangeStart && year <= rangeEnd) {
                    overlap = true;
                    break;
                }
            }
        }
        if (overlap) {
            counts.tp++;
        } else {
            counts.fn++;
            if (predictedPositive) {
                counts.fp++;
            }
        }
    }

    private static void evaluatePart(GoldenExample.ExpectedFields expected, Set<String> predictedParts, FieldCounts counts) {
        Set<String> expectedParts = normalizePartSet(expected.partKeywords());
        Set<String> predictedPartSet = normalizePartSet(predictedParts);
        boolean expectedPositive = !expectedParts.isEmpty();
        boolean predictedPositive = !predictedPartSet.isEmpty();
        boolean matched = false;
        if (expectedPositive && predictedPositive) {
            for (String predicted : predictedPartSet) {
                if (expectedParts.contains(predicted)) {
                    matched = true;
                    break;
                }
            }
        }

        if (expectedPositive) {
            if (matched) {
                counts.tp++;
            } else {
                counts.fn++;
                if (predictedPositive) {
                    counts.fp++;
                }
            }
            return;
        }
        if (predictedPositive) {
            counts.fp++;
            return;
        }
        counts.tn++;
    }

    private static double precision(FieldCounts counts) {
        return safeRate(counts.tp, counts.tp + counts.fp);
    }

    private static double recall(FieldCounts counts) {
        return safeRate(counts.tp, counts.tp + counts.fn);
    }

    private static double f1(FieldCounts counts) {
        double p = precision(counts);
        double r = recall(counts);
        if (p <= 0d || r <= 0d) {
            return 0d;
        }
        return 2d * p * r / (p + r);
    }

    private static double falsePositiveRate(FieldCounts counts) {
        return safeRate(counts.fp, counts.fp + counts.tn);
    }

    private static double safeRate(double numerator, double denominator) {
        if (denominator <= 0d) {
            return 0d;
        }
        return numerator / denominator;
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return DatasetTextHeuristics.normalizeForSearch(value).trim();
    }

    private static Set<String> normalizePartSet(Iterable<String> values) {
        if (values == null) {
            return Set.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String value : values) {
            String normalized = normalizePart(value);
            if (normalized == null) {
                continue;
            }
            out.add(normalized);
        }
        return out.isEmpty() ? Set.of() : Set.copyOf(out);
    }

    private static String normalizePart(String value) {
        String normalized = normalize(value);
        if (normalized == null) {
            return null;
        }
        normalized = normalized.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (normalized.isBlank()) {
            return null;
        }
        return normalized.replaceAll("\\s+", " ");
    }

    private static boolean intersects(Set<String> left, Set<String> right) {
        if (left == null || right == null || left.isEmpty() || right.isEmpty()) {
            return false;
        }
        for (String value : left) {
            if (right.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> extractPredictedBrandSet(JsonNode signalsNode) {
        if (signalsNode != null && signalsNode.has("vehicleBrands")) {
            return extractLowerSet(signalsNode.get("vehicleBrands"));
        }
        return extractLowerSet(signalsNode.path("brandsDetected"));
    }

    private static Set<String> extractLowerSet(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return Set.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (JsonNode node : arrayNode) {
            String value = normalize(node.asText(""));
            if (value == null || value.isBlank()) {
                continue;
            }
            out.add(value);
        }
        return Set.copyOf(out);
    }

    private static Set<Integer> extractYearSet(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return Set.of();
        }
        LinkedHashSet<Integer> out = new LinkedHashSet<>();
        for (JsonNode node : arrayNode) {
            String value = node.asText("");
            if (value == null || value.isBlank()) {
                continue;
            }
            try {
                int year = Integer.parseInt(value.trim());
                if (year >= 1900 && year <= 2100) {
                    out.add(year);
                }
            } catch (Exception ignored) {
            }
        }
        return Set.copyOf(out);
    }

    private static ContentType parseContentType(String raw) {
        if (raw == null || raw.isBlank()) {
            return ContentType.UNKNOWN;
        }
        try {
            return ContentType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ignored) {
            return ContentType.UNKNOWN;
        }
    }

    private static final class FieldCounts {
        private int tp = 0;
        private int fp = 0;
        private int fn = 0;
        private int tn = 0;
        private final Map<String, Integer> extra = new LinkedHashMap<>();

        private Map<String, Integer> toMap() {
            Map<String, Integer> map = new LinkedHashMap<>();
            map.put("tp", tp);
            map.put("fp", fp);
            map.put("fn", fn);
            map.put("tn", tn);
            map.putAll(extra);
            return map;
        }
    }

    public record EvaluationSummary(
            int goldenExamples,
            int matchedExamples,
            int missingExamples,
            List<String> missingIds,
            EvaluationMetrics metrics,
            Map<String, Object> counters
    ) {
    }
}
