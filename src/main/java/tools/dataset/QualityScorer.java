package tools.dataset;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class QualityScorer {
    private static final double PRICE_WEIGHT = 0.25d;
    private static final double BRAND_WEIGHT = 0.20d;
    private static final double YEAR_WEIGHT = 0.20d;
    private static final double COMPAT_WEIGHT = 0.15d;
    private static final double SKU_WEIGHT = 0.10d;
    private static final double NOISE_PENALTY = 0.30d;
    private static final double SHORT_OR_LINK_PENALTY = 0.20d;
    private static final double STOP_CHUNK_PENALTY = 0.15d;
    private static final double COMPATIBLE_AMBIGUITY_PENALTY = 0.12d;

    private static final Set<String> COMPAT_HINTS = Set.of(
            "compativel", "aplicacao", "serve em", "aplica-se", "aplica se"
    );

    public double score(String chunk, ContentType contentType, AutomotiveSignalsExtractor.Signals signals) {
        return scoreWithBreakdown(chunk, contentType, signals, ExtractionMode.DISCOVER).score();
    }

    public ScoreBreakdown scoreWithBreakdown(String chunk, ContentType contentType, AutomotiveSignalsExtractor.Signals signals) {
        return scoreWithBreakdown(chunk, contentType, signals, ExtractionMode.DISCOVER);
    }

    public double score(
            String chunk,
            ContentType contentType,
            AutomotiveSignalsExtractor.Signals signals,
            ExtractionMode mode
    ) {
        return scoreWithBreakdown(chunk, contentType, signals, mode).score();
    }

    public ScoreBreakdown scoreWithBreakdown(
            String chunk,
            ContentType contentType,
            AutomotiveSignalsExtractor.Signals signals,
            ExtractionMode mode
    ) {
        String text = DatasetTextHeuristics.safe(chunk);
        String normalized = DatasetTextHeuristics.normalizeForSearch(text);
        AutomotiveSignalsExtractor.Signals safeSignals = signals == null ? AutomotiveSignalsExtractor.Signals.empty() : signals;
        ExtractionMode safeMode = mode == null ? ExtractionMode.DISCOVER : mode;

        Map<String, Double> applied = new LinkedHashMap<>();
        double score = 0d;

        if (DatasetTextHeuristics.hasPrice(text)) {
            score += PRICE_WEIGHT;
            applied.put("price", PRICE_WEIGHT);
        }
        List<String> vehicleBrands = safeSignals.vehicleBrands();
        if (vehicleBrands != null && !vehicleBrands.isEmpty()) {
            score += BRAND_WEIGHT;
            applied.put("brand", BRAND_WEIGHT);
        }
        if (safeSignals.yearsDetected() != null && !safeSignals.yearsDetected().isEmpty()) {
            score += YEAR_WEIGHT;
            applied.put("year", YEAR_WEIGHT);
        }
        if (DatasetTextHeuristics.containsAny(normalized, COMPAT_HINTS)) {
            score += COMPAT_WEIGHT;
            applied.put("compatibility", COMPAT_WEIGHT);
        }
        if (DatasetTextHeuristics.hasSkuCode(text)) {
            score += SKU_WEIGHT;
            applied.put("sku", SKU_WEIGHT);
        }

        if (contentType == ContentType.NOISE || DatasetTextHeuristics.hasStrongTemplateNoise(text)) {
            score -= NOISE_PENALTY;
            applied.put("noisePenalty", -NOISE_PENALTY);
        }
        if (DatasetTextHeuristics.isVeryShort(text) || DatasetTextHeuristics.isRepetitive(text) || DatasetTextHeuristics.looksLikeMenu(text)) {
            score -= SHORT_OR_LINK_PENALTY;
            applied.put("shortOrLinkPenalty", -SHORT_OR_LINK_PENALTY);
        }
        if (DatasetTextHeuristics.looksLikeStopChunk(text)) {
            score -= STOP_CHUNK_PENALTY;
            applied.put("stopChunkPenalty", -STOP_CHUNK_PENALTY);
        }
        if (safeMode == ExtractionMode.COMPATIBLE && isAmbiguousForCompatibility(safeSignals)) {
            score -= COMPATIBLE_AMBIGUITY_PENALTY;
            applied.put("compatibleAmbiguityPenalty", -COMPATIBLE_AMBIGUITY_PENALTY);
        }

        double clamped = clamp01(score);
        return new ScoreBreakdown(clamped, applied);
    }

    public String histogramBucket(double score) {
        double value = clamp01(score);
        if (value < 0.2d) {
            return "0.0-0.2";
        }
        if (value < 0.4d) {
            return "0.2-0.4";
        }
        if (value < 0.6d) {
            return "0.4-0.6";
        }
        if (value < 0.8d) {
            return "0.6-0.8";
        }
        return "0.8-1.0";
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("range", "0.0-1.0");
        map.put("weights", Map.of(
                "price", PRICE_WEIGHT,
                "brand", BRAND_WEIGHT,
                "year", YEAR_WEIGHT,
                "compatibility", COMPAT_WEIGHT,
                "sku", SKU_WEIGHT
        ));
        map.put("penalties", Map.of(
                "noiseOrPlaceholder", NOISE_PENALTY,
                "shortOrLinked", SHORT_OR_LINK_PENALTY,
                "stopChunk", STOP_CHUNK_PENALTY,
                "compatibleAmbiguity", COMPATIBLE_AMBIGUITY_PENALTY
        ));
        map.put("compatibilityHints", COMPAT_HINTS);
        return map;
    }

    private static boolean isAmbiguousForCompatibility(AutomotiveSignalsExtractor.Signals signals) {
        if (signals == null) {
            return false;
        }
        int mentionCount = signals.brandMentions() == null ? 0 : signals.brandMentions().size();
        int vehicleCount = signals.vehicleBrands() == null ? 0 : signals.vehicleBrands().size();
        return mentionCount >= 2 && vehicleCount != 1;
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        if (value < 0d) {
            return 0d;
        }
        if (value > 1d) {
            return 1d;
        }
        return value;
    }

    public record ScoreBreakdown(double score, Map<String, Double> appliedRules) {
    }
}
