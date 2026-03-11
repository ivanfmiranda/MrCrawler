package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationProperties;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationQualityGateReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationRunManifest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalizationQualityGateEvaluatorTest {

    @Test
    void shouldFailWhenRequiredEntityTypeIsMissing() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.getQualityGate().setEnabled(true);
        properties.getQualityGate().setRequiredEntityTypes(List.of("part"));
        properties.getQualityGate().setMinEntities(1);

        NormalizationQualityGateEvaluator evaluator = new NormalizationQualityGateEvaluator(properties);
        NormalizationResult result = buildResult(List.of(), 0.9d, 0, 0);

        NormalizationQualityGateReport gate = evaluator.evaluate(result);
        assertFalse(gate.passed());
        assertTrue(gate.failedReasons().stream().anyMatch(v -> v.contains("required_entity_type:part")));
    }

    @Test
    void shouldPassWhenThresholdsAreSatisfied() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.getQualityGate().setEnabled(true);
        properties.getQualityGate().setRequiredEntityTypes(List.of("part"));
        properties.getQualityGate().setMinEntities(1);
        properties.getQualityGate().setMinAverageConfidence(0.5d);
        properties.getQualityGate().setMaxDuplicateRate(0.8d);
        properties.getQualityGate().setMaxRejectedRate(0.8d);

        NormalizationQualityGateEvaluator evaluator = new NormalizationQualityGateEvaluator(properties);
        Entity part = Entity.of("part", "https://example.com/p", "regex");
        part.attributes().put("code", "ABC-1");
        part.setConfidence(0.9d);

        NormalizationResult result = buildResult(List.of(part), 0.9d, 0, 0);
        NormalizationQualityGateReport gate = evaluator.evaluate(result);

        assertTrue(gate.passed());
        assertTrue(gate.qualityScore() > 0.5d);
    }

    private static NormalizationResult buildResult(List<Entity> entities, double avgConfidence, int duplicates, int rejected) {
        return new NormalizationResult(
                "autoparts",
                List.of("regex"),
                entities,
                List.of(),
                List.of(),
                duplicates,
                rejected,
                0,
                avgConfidence,
                Map.of("regex", (long) entities.size()),
                new NormalizationRunManifest("autoparts", List.of("regex"), "dev", "fp", "run", "a", "b", entities.size(), 0, 0),
                new NormalizationReport(Map.of(), Map.of(), 0d, Map.of(), List.of(), List.of()),
                List.of()
        );
    }
}
