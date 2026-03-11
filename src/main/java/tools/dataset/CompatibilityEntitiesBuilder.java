package tools.dataset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CompatibilityEntitiesBuilder {
    private static final Pattern SKU_PATTERN = Pattern.compile("\\b[A-Z0-9\\-]{6,}\\b");
    private static final double DEFAULT_COMPATIBLE_MIN_CONFIDENCE = 0.75d;

    public CompatibilityEntities build(
            ContentType contentType,
            String chunk,
            AutomotiveSignalsExtractor.Signals signals,
            double qualityScore
    ) {
        return build(contentType, chunk, signals, qualityScore, ExtractionMode.DISCOVER, 0d);
    }

    public CompatibilityEntities build(
            ContentType contentType,
            String chunk,
            AutomotiveSignalsExtractor.Signals signals,
            double qualityScore,
            ExtractionMode mode
    ) {
        double minConfidence = mode == ExtractionMode.COMPATIBLE ? DEFAULT_COMPATIBLE_MIN_CONFIDENCE : 0d;
        return build(contentType, chunk, signals, qualityScore, mode, minConfidence);
    }

    public CompatibilityEntities build(
            ContentType contentType,
            String chunk,
            AutomotiveSignalsExtractor.Signals signals,
            double qualityScore,
            ExtractionMode mode,
            double minCandidateConfidence
    ) {
        if (contentType != ContentType.PRODUCT) {
            return CompatibilityEntities.empty();
        }

        ExtractionMode safeMode = mode == null ? ExtractionMode.DISCOVER : mode;
        double effectiveMinConfidence = safeMode == ExtractionMode.COMPATIBLE
                ? clamp01(Math.max(DEFAULT_COMPATIBLE_MIN_CONFIDENCE, minCandidateConfidence))
                : clamp01(minCandidateConfidence);
        AutomotiveSignalsExtractor.Signals safe = signals == null ? AutomotiveSignalsExtractor.Signals.empty() : signals;
        List<String> brands = limit(preferVehicleBrands(safe), 3);
        List<String> models = limit(safe.modelsDetected(), 3);
        List<String> years = limit(safe.yearsDetected(), 8);
        List<String> keywords = limit(safe.partKeywords(), 8);
        String sku = firstSku(chunk);
        String category = keywords.isEmpty() ? inferCategory(chunk) : keywords.get(0);

        List<VehicleRef> vehicleRefs = new ArrayList<>();
        if (!brands.isEmpty()) {
            for (String brand : brands) {
                vehicleRefs.add(new VehicleRef(brand, models.isEmpty() ? null : models.get(0), null, years));
            }
        } else if (safeMode != ExtractionMode.COMPATIBLE && !years.isEmpty()) {
            vehicleRefs.add(new VehicleRef("UNKNOWN", models.isEmpty() ? null : models.get(0), null, years));
        }

        List<PartRef> partRefs = new ArrayList<>();
        if (!keywords.isEmpty() || sku != null || category != null) {
            partRefs.add(new PartRef(category, keywords, sku));
        }

        List<CompatibilityCandidate> candidates = new ArrayList<>();
        if (!vehicleRefs.isEmpty() && !partRefs.isEmpty()) {
            PartRef primaryPart = partRefs.get(0);
            for (VehicleRef vehicle : vehicleRefs) {
                double confidence = confidence(vehicle, primaryPart, qualityScore);
                double rounded = round3(confidence);
                if (rounded < effectiveMinConfidence) {
                    continue;
                }
                candidates.add(new CompatibilityCandidate(vehicle, primaryPart, rounded));
            }
        }
        return new CompatibilityEntities(
                List.copyOf(vehicleRefs),
                List.copyOf(partRefs),
                List.copyOf(candidates)
        );
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("enabledForContentType", ContentType.PRODUCT.name());
        map.put("skuPattern", SKU_PATTERN.pattern());
        map.put("confidence", "candidate_only_not_ground_truth");
        map.put("defaultCompatibleMinConfidence", DEFAULT_COMPATIBLE_MIN_CONFIDENCE);
        map.put("modeProfiles", Map.of(
                "DISCOVER", "no_minimum_candidate_confidence",
                "COMPATIBLE", "candidate_confidence_threshold_and_no_unknown_brand"
        ));
        map.put("vehicleRefFields", List.of("brand", "model", "generation", "years"));
        map.put("partRefFields", List.of("category", "keywords", "sku"));
        return map;
    }

    private static List<String> limit(List<String> values, int max) {
        if (values == null || values.isEmpty() || max <= 0) {
            return List.of();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            unique.add(value.trim());
            if (unique.size() >= max) {
                break;
            }
        }
        return List.copyOf(unique);
    }

    private static List<String> preferVehicleBrands(AutomotiveSignalsExtractor.Signals signals) {
        if (signals == null) {
            return List.of();
        }
        return signals.vehicleBrands() == null ? List.of() : signals.vehicleBrands();
    }

    private static String firstSku(String chunk) {
        Matcher matcher = SKU_PATTERN.matcher(DatasetTextHeuristics.safe(chunk));
        while (matcher.find()) {
            String token = matcher.group();
            if (token == null || token.isBlank()) {
                continue;
            }
            boolean hasLetter = token.chars().anyMatch(Character::isLetter);
            boolean hasDigit = token.chars().anyMatch(Character::isDigit);
            if (hasLetter && hasDigit) {
                return token.toUpperCase();
            }
        }
        return null;
    }

    private static String inferCategory(String chunk) {
        String normalized = DatasetTextHeuristics.normalizeForSearch(chunk);
        if (normalized.contains("amortecedor")) return "amortecedor";
        if (normalized.contains("pastilha")) return "pastilha";
        if (normalized.contains("filtro")) return "filtro";
        if (normalized.contains("farol") || normalized.contains("lente")) return "iluminacao";
        if (normalized.contains("grade")) return "grade";
        if (normalized.contains("emblema")) return "emblema";
        return null;
    }

    private static double confidence(VehicleRef vehicleRef, PartRef partRef, double qualityScore) {
        double score = 0.25d;
        if (vehicleRef != null && vehicleRef.brand() != null && !vehicleRef.brand().isBlank() && !"UNKNOWN".equalsIgnoreCase(vehicleRef.brand())) {
            score += 0.20d;
        }
        if (vehicleRef != null && vehicleRef.model() != null && !vehicleRef.model().isBlank()) {
            score += 0.15d;
        }
        if (vehicleRef != null && vehicleRef.years() != null && !vehicleRef.years().isEmpty()) {
            score += 0.20d;
        }
        if (partRef != null && partRef.category() != null && !partRef.category().isBlank()) {
            score += 0.10d;
        }
        if (partRef != null && partRef.sku() != null && !partRef.sku().isBlank()) {
            score += 0.10d;
        }
        score += 0.20d * Math.max(0d, Math.min(1d, qualityScore));
        if (score > 0.98d) {
            return 0.98d;
        }
        if (score < 0.05d) {
            return 0.05d;
        }
        return score;
    }

    private static double round3(double value) {
        return Math.round(value * 1_000d) / 1_000d;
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

    public record VehicleRef(String brand, String model, String generation, List<String> years) {
    }

    public record PartRef(String category, List<String> keywords, String sku) {
    }

    public record CompatibilityCandidate(VehicleRef vehicleRef, PartRef partRef, double confidence) {
    }

    public record CompatibilityEntities(
            List<VehicleRef> vehicleRefs,
            List<PartRef> partRefs,
            List<CompatibilityCandidate> compatibilityCandidates
    ) {
        public static CompatibilityEntities empty() {
            return new CompatibilityEntities(List.of(), List.of(), List.of());
        }
    }
}
