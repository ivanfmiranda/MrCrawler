package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationProperties;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationQualityGateReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class NormalizationQualityGateEvaluator {
    private final NormalizationProperties properties;

    public NormalizationQualityGateEvaluator(NormalizationProperties properties) {
        this.properties = properties;
    }

    public NormalizationQualityGateReport evaluate(NormalizationResult result) {
        NormalizationProperties.QualityGate gate = properties.getQualityGate();
        if (result == null) {
            return new NormalizationQualityGateReport(
                    gate.isEnabled(),
                    !gate.isEnabled(),
                    0d,
                    List.of("missing_result"),
                    Map.of()
            );
        }

        int entities = result.entities().size();
        int duplicates = Math.max(0, result.duplicatesSkipped());
        int rejected = Math.max(0, result.rejectedByValidators());
        int processed = Math.max(1, entities + duplicates + rejected);
        double duplicateRate = duplicates / (double) processed;
        double rejectedRate = rejected / (double) processed;
        double averageConfidence = clamp01(result.averageConfidence());

        Map<String, Long> typeCounts = new LinkedHashMap<>();
        result.entities().forEach(entity ->
                typeCounts.merge(normalize(entity.type()), 1L, Long::sum)
        );

        List<String> failures = new ArrayList<>();
        if (entities < Math.max(0, gate.getMinEntities())) {
            failures.add("min_entities");
        }
        if (averageConfidence < clamp01(gate.getMinAverageConfidence())) {
            failures.add("min_average_confidence");
        }
        if (rejectedRate > clamp01(gate.getMaxRejectedRate())) {
            failures.add("max_rejected_rate");
        }
        if (duplicateRate > clamp01(gate.getMaxDuplicateRate())) {
            failures.add("max_duplicate_rate");
        }
        for (String required : gate.getRequiredEntityTypes()) {
            String type = normalize(required);
            if (type.isBlank()) {
                continue;
            }
            if (!typeCounts.containsKey(type) || typeCounts.get(type) <= 0L) {
                failures.add("required_entity_type:" + type);
            }
        }

        double volumeScore = Math.min(1d, entities / (double) Math.max(1, gate.getMinEntities()));
        double qualityScore = clamp01(
                (averageConfidence * 0.50d)
                        + ((1d - rejectedRate) * 0.25d)
                        + ((1d - duplicateRate) * 0.15d)
                        + (volumeScore * 0.10d)
        );

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("entities", entities);
        metrics.put("duplicatesSkipped", duplicates);
        metrics.put("rejectedByValidators", rejected);
        metrics.put("processed", processed);
        metrics.put("averageConfidence", averageConfidence);
        metrics.put("duplicateRate", duplicateRate);
        metrics.put("rejectedRate", rejectedRate);
        metrics.put("requiredEntityTypes", List.copyOf(gate.getRequiredEntityTypes()));
        metrics.put("entityTypeCounts", typeCounts);
        metrics.put("thresholds", Map.of(
                "minEntities", gate.getMinEntities(),
                "minAverageConfidence", gate.getMinAverageConfidence(),
                "maxRejectedRate", gate.getMaxRejectedRate(),
                "maxDuplicateRate", gate.getMaxDuplicateRate()
        ));

        if (!gate.isEnabled()) {
            return new NormalizationQualityGateReport(false, true, qualityScore, List.of(), metrics);
        }
        return new NormalizationQualityGateReport(true, failures.isEmpty(), qualityScore, failures, metrics);
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, value));
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
