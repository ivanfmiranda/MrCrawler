package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Relation;
import com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts.AutoPartsCompatibilityValidator;
import com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts.AutoPartsDomExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts.AutoPartsLlmOptionalExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts.AutoPartsPartValidator;
import com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts.AutoPartsProfile;
import com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts.AutoPartsRegexExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts.AutoPartsVehicleValidator;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalizationEngineTest {

    @Test
    void engineShouldUseConfiguredProfileAndExtractors() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.setEnabled(true);
        properties.setProfile("autoparts");
        properties.setExtractors(List.of("regex"));
        properties.setDedupeScope("run");

        NormalizationEngine engine = new NormalizationEngine(properties, List.of(buildProfile()));
        NormalizationInput input = NormalizationInput.of(
                "https://example.com/part-1",
                "Pastilha freio Gol G5",
                "text/plain",
                "",
                "EAN 7891234567890 codigo OEM ABC-123 aplicacao gol 2012-2018"
        );

        NormalizationResult result = engine.normalize(input);
        assertTrue(result.extractorsApplied().contains("regex"));
        assertFalse(result.extractorsApplied().contains("dom"));
        assertFalse(result.entities().isEmpty());
        assertTrue(result.entities().stream().allMatch(v -> !v.provenance().extractorId().isBlank()));
        assertNotNull(result.manifest());
        assertFalse(result.manifest().configFingerprint().isBlank());
    }

    @Test
    void engineShouldBeDeterministicForSameInputAndConfig() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.setEnabled(true);
        properties.setProfile("autoparts");
        properties.setExtractors(List.of("regex", "dom"));
        properties.setDedupeScope("run");

        NormalizationEngine engine = new NormalizationEngine(properties, List.of(buildProfile()));
        NormalizationInput input = NormalizationInput.of(
                "https://example.com/item",
                "Filtro de oleo Corsa",
                "text/plain",
                "",
                "Filtro de oleo Corsa 1.4 codigo FO-123 marca Acme aplicacao corsa 2010-2014 EAN 7891234567890"
        );

        NormalizationResult first = engine.normalize(input);
        NormalizationResult second = engine.normalize(input);

        assertEquals(signature(first.entities()), signature(second.entities()));
        assertEquals(signatureRelations(first.relations()), signatureRelations(second.relations()));
        assertEquals(first.duplicatesSkipped(), second.duplicatesSkipped());
        assertEquals(first.rejectedByValidators(), second.rejectedByValidators());
        assertEquals(first.averageConfidence(), second.averageConfidence(), 0.0000001d);
    }

    @Test
    void engineShouldRecordMergeLineageByTypeAndScope() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.setEnabled(true);
        properties.setProfile("autoparts");
        properties.setExtractors(List.of("regex"));
        properties.setDedupeScope("run");

        NormalizationEngine engine = new NormalizationEngine(properties, List.of(buildProfile()));

        NormalizationInput first = new NormalizationInput(
                "run-1",
                "chunk-a",
                "https://example.com/a",
                "Part A",
                "text/plain",
                "",
                "EAN 7891234567890 codigo OEM ABC-123 aplicacao gol 2012-2018"
        );
        NormalizationInput second = new NormalizationInput(
                "run-1",
                "chunk-b",
                "https://example.com/b",
                "Part B",
                "text/plain",
                "",
                "EAN 7891234567890 codigo OEM ABC-123 aplicacao gol 2012-2018"
        );

        NormalizationResult result = engine.normalize("autoparts", List.of("regex"), List.of(first, second));
        assertTrue(result.duplicatesSkipped() > 0);
        assertFalse(result.merges().isEmpty());
        assertTrue(result.merges().stream().allMatch(v -> "run".equalsIgnoreCase(v.scope())));
        assertTrue(result.merges().stream().allMatch(v -> !v.entityType().isBlank()));
    }

    @Test
    void llmOptionalShouldBeGuardedWhenDisabled() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.setEnabled(true);
        properties.setProfile("autoparts");
        properties.setExtractors(List.of("llm_optional"));
        properties.setDedupeScope("run");
        properties.getLlm().setEnabled(false);

        NormalizationEngine engine = new NormalizationEngine(properties, List.of(buildProfile()));
        NormalizationInput input = NormalizationInput.of(
                "https://example.com/item",
                "item",
                "text/plain",
                "",
                "algum texto"
        );

        NormalizationResult result = engine.normalize(input);
        NormalizationResult second = engine.normalize(input);
        assertTrue(result.notes().stream().anyMatch(v -> v.contains("llm_optional traceId=")));
        assertTrue(result.notes().stream().anyMatch(v -> v.contains("reason=llm_disabled")));
        assertEquals(result.notes(), second.notes());
    }

    @Test
    void shouldReportInputFilteringWhenInputsAreEmpty() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.setEnabled(true);
        properties.setProfile("autoparts");
        properties.setExtractors(List.of("regex"));

        NormalizationEngine engine = new NormalizationEngine(properties, List.of(buildProfile()));
        NormalizationInput blank = new NormalizationInput(
                "run-1",
                "chunk-1",
                "https://example.com/blank",
                "blank",
                "text/plain",
                "",
                "   "
        );

        NormalizationResult result = engine.normalize("autoparts", List.of("regex"), List.of(blank));
        assertTrue(result.entities().isEmpty());
        assertTrue(result.extractorsApplied().isEmpty());
        assertTrue(result.notes().contains("No normalization inputs."));
        assertTrue(result.notes().stream().anyMatch(v -> v.startsWith("inputsTotal=1")));
        assertTrue(result.notes().stream().anyMatch(v -> v.startsWith("inputsAfterFilters=0")));
        assertTrue(result.notes().stream().anyMatch(v -> v.startsWith("filtered:emptyContent=1")));
    }

    @Test
    void shouldReportWhenConfiguredExtractorsDoNotMatchProfile() {
        NormalizationProperties properties = new NormalizationProperties();
        properties.setEnabled(true);
        properties.setProfile("autoparts");
        properties.setExtractors(List.of("unknown_extractor"));

        NormalizationEngine engine = new NormalizationEngine(properties, List.of(buildProfile()));
        NormalizationInput input = NormalizationInput.of(
                "https://example.com/item",
                "Amortecedor Gol",
                "text/plain",
                "",
                "codigo OEM ABC-123 aplicacao gol 2012-2018"
        );

        NormalizationResult result = engine.normalize(input);
        assertTrue(result.entities().isEmpty());
        assertTrue(result.extractorsApplied().isEmpty());
        assertTrue(result.notes().contains("No extractors selected by request/config."));
        assertTrue(result.notes().stream().anyMatch(v -> v.startsWith("availableExtractors=")));
        assertTrue(result.notes().stream().anyMatch(v -> v.startsWith("requestedExtractors=")));
    }

    private static AutoPartsProfile buildProfile() {
        return new AutoPartsProfile(
                new AutoPartsDomExtractor(),
                new AutoPartsRegexExtractor(),
                new AutoPartsLlmOptionalExtractor(),
                new AutoPartsPartValidator(),
                new AutoPartsVehicleValidator(),
                new AutoPartsCompatibilityValidator()
        );
    }

    private static String signature(List<Entity> entities) {
        return entities.stream()
                .sorted(Comparator.comparing(Entity::id))
                .map(v -> v.id() + "|" + v.type() + "|" + String.format("%.6f", v.confidence()) + "|" + v.canonicalText())
                .collect(Collectors.joining("\n"));
    }

    private static String signatureRelations(List<Relation> relations) {
        return relations.stream()
                .sorted(Comparator.comparing(Relation::type).thenComparing(Relation::fromEntityId).thenComparing(Relation::toEntityId))
                .map(v -> v.type() + "|" + v.fromEntityId() + "|" + v.toEntityId())
                .collect(Collectors.joining("\n"));
    }
}
