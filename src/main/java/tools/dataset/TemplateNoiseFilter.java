package tools.dataset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class TemplateNoiseFilter {
    private final int placeholderThreshold;
    private final double placeholderDensityThreshold;
    private final Map<String, Set<String>> seenFingerprintsByUrlRun = new HashMap<>();
    private final Map<String, List<ChunkSketch>> semanticSketchesByUrlRun = new HashMap<>();
    private final double semanticSimilarityThreshold;

    public TemplateNoiseFilter() {
        this(3, 0.08d, 0.88d);
    }

    public TemplateNoiseFilter(int placeholderThreshold, double placeholderDensityThreshold) {
        this(placeholderThreshold, placeholderDensityThreshold, 0.88d);
    }

    public TemplateNoiseFilter(int placeholderThreshold, double placeholderDensityThreshold, double semanticSimilarityThreshold) {
        this.placeholderThreshold = Math.max(1, placeholderThreshold);
        this.placeholderDensityThreshold = Math.max(0d, placeholderDensityThreshold);
        this.semanticSimilarityThreshold = Math.max(0.50d, Math.min(0.99d, semanticSimilarityThreshold));
    }

    public Decision decide(ObjectNode row, ContentType contentType) {
        String chunk = textValue(row == null ? null : row.get("chunk"));
        if (contentType == ContentType.NOISE) {
            return Decision.drop("content_type_noise");
        }

        int placeholders = DatasetTextHeuristics.countPlaceholders(chunk);
        int tokens = Math.max(1, DatasetTextHeuristics.tokenizeForFrequency(chunk).size());
        double density = placeholders / (double) tokens;
        if (placeholders >= placeholderThreshold && density >= placeholderDensityThreshold) {
            return Decision.drop("template_placeholder_burst");
        }

        if (DatasetTextHeuristics.looksLikePureMenu(chunk)) {
            return Decision.drop("pure_menu");
        }
        if (DatasetTextHeuristics.looksLikeStopChunk(chunk)) {
            return Decision.drop("stop_chunk_promo_footer");
        }

        String runId = textValue(row == null ? null : row.get("runId"));
        String url = textValue(row == null ? null : row.get("url"));
        String dedupeKey = runId + "|" + url;
        String fingerprint = DatasetTextHeuristics.sha256Hex(DatasetTextHeuristics.normalizeForDedupe(chunk));
        Set<String> seen = seenFingerprintsByUrlRun.computeIfAbsent(dedupeKey, ignored -> new HashSet<>());
        if (!fingerprint.isBlank() && !seen.add(fingerprint)) {
            return Decision.drop("duplicate_local_url_run");
        }

        ChunkSketch current = ChunkSketch.from(chunk);
        List<ChunkSketch> semantic = semanticSketchesByUrlRun.computeIfAbsent(dedupeKey, ignored -> new java.util.ArrayList<>());
        for (ChunkSketch previous : semantic) {
            double similarity = previous.similarity(current);
            if (similarity >= semanticSimilarityThreshold) {
                return Decision.drop("semantic_duplicate_local_url_run");
            }
        }
        semantic.add(current);
        return Decision.allow();
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("dropContentTypeNoise", true);
        map.put("placeholderThreshold", placeholderThreshold);
        map.put("placeholderDensityThreshold", placeholderDensityThreshold);
        map.put("dropPureMenu", true);
        map.put("dropStopChunks", true);
        map.put("dedupeScope", "url+runId");
        map.put("semanticSimilarityThreshold", semanticSimilarityThreshold);
        return map;
    }

    private static String textValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return "";
        }
        return node.asText("");
    }

    public record Decision(boolean keep, String reason) {
        public static Decision allow() {
            return new Decision(true, "kept");
        }

        public static Decision drop(String reason) {
            return new Decision(false, reason == null || reason.isBlank() ? "dropped" : reason);
        }
    }

    private record ChunkSketch(Set<String> tokens, int tokenCount) {
        private static ChunkSketch from(String chunk) {
            List<String> raw = DatasetTextHeuristics.tokenizeForFrequency(chunk);
            LinkedHashSet<String> unique = new LinkedHashSet<>();
            for (String token : raw) {
                if (unique.size() >= 120) {
                    break;
                }
                unique.add(token);
            }
            return new ChunkSketch(Set.copyOf(unique), unique.size());
        }

        private double similarity(ChunkSketch other) {
            if (other == null || tokens.isEmpty() || other.tokens.isEmpty()) {
                return 0d;
            }
            Set<String> left = tokens.size() <= other.tokens.size() ? tokens : other.tokens;
            Set<String> right = left == tokens ? other.tokens : tokens;
            int overlap = 0;
            for (String value : left) {
                if (right.contains(value)) {
                    overlap++;
                }
            }
            double containment = overlap / (double) Math.max(1, Math.min(tokenCount, other.tokenCount));
            double jaccard = overlap / (double) Math.max(1, tokens.size() + other.tokens.size() - overlap);
            return Math.max(containment, jaccard);
        }
    }
}
