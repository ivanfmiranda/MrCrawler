package tools.dataset;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomotiveSignalsExtractorTest {
    private final AutomotiveSignalsExtractor extractor = new AutomotiveSignalsExtractor();

    @Test
    void shouldPopulateCodesAndDimensionsInSignals() {
        String text = "Amortecedor BOSCH 0986AF1234 para BMW 320i 2016 a 2018. "
                + "Medidas: 20 x 10 x 5 cm. Peso: 1,2 kg. OEM: 6Q0 407 151.";

        AutomotiveSignalsExtractor.Signals signals = extractor.extract(
                "Amortecedor BMW",
                text,
                List.of("amortecedor", "bmw"),
                ContentType.PRODUCT,
                ExtractionMode.COMPATIBLE
        );

        assertTrue(signals.hasUsefulCode());
        assertTrue(signals.hasCompleteDimensions());
        assertTrue(signals.codes().stream().anyMatch(code -> "OEM".equals(code.type()) && "6Q0407151".equals(code.value())));
        assertTrue(signals.codes().stream().anyMatch(code -> "MANUFACTURER".equals(code.type()) && "0986AF1234".equals(code.value())));
    }

    @Test
    void shouldExposeJsonLdEvidenceForCodesAndDimensions() {
        String jsonLd = "<script type=\"application/ld+json\">{\"@type\":\"Product\","
                + "\"gtin13\":\"7894900011517\","
                + "\"mpn\":\"A2058850123\","
                + "\"additionalProperty\":["
                + "{\"name\":\"Altura\",\"value\":\"10 cm\"},"
                + "{\"name\":\"Largura\",\"value\":\"20 cm\"},"
                + "{\"name\":\"Comprimento\",\"value\":\"5 cm\"},"
                + "{\"name\":\"Peso\",\"value\":\"1,2 kg\"}"
                + "]}</script>";

        AutomotiveSignalsExtractor.ExtractionResult result = extractor.extractWithEvidence(
                "Parachoque Mercedes",
                jsonLd,
                List.of("parachoque"),
                ContentType.PRODUCT,
                ExtractionMode.DISCOVER
        );

        AutomotiveSignalsExtractor.Signals signals = result.signals();
        assertTrue(signals.codes().stream().anyMatch(code -> "EAN".equals(code.type()) && "7894900011517".equals(code.value())));
        assertTrue(signals.codes().stream().anyMatch(code -> "OEM".equals(code.type()) && "A2058850123".equals(code.value())));
        assertEquals(50, signals.dimensions().lengthMm());
        assertEquals(200, signals.dimensions().widthMm());
        assertEquals(100, signals.dimensions().heightMm());
        assertEquals(1200, signals.dimensions().weightG());
        assertTrue(result.evidence().codeStrategyHits().getOrDefault("jsonld", 0) > 0);
        assertTrue(result.evidence().dimensionStrategyHits().getOrDefault("jsonld", 0) > 0);
    }

    @Test
    void shouldMergeSpecBlockSignalsBeforeTextHeuristics() {
        String html = """
                <div class="specifications">
                  <table>
                    <tr><th>Altura</th><td>10 cm</td></tr>
                    <tr><th>Largura</th><td>5 cm</td></tr>
                    <tr><th>Comprimento</th><td>20 cm</td></tr>
                    <tr><th>Peso</th><td>1,2 kg</td></tr>
                    <tr><th>OEM</th><td>A2058850123</td></tr>
                  </table>
                </div>
                """;

        AutomotiveSignalsExtractor.ExtractionResult result = extractor.extractWithEvidence(
                "Parachoque Mercedes",
                html,
                List.of("parachoque"),
                ContentType.PRODUCT,
                ExtractionMode.DISCOVER
        );

        AutomotiveSignalsExtractor.Signals signals = result.signals();
        assertTrue(signals.hasCompleteDimensions());
        assertTrue(signals.codes().stream().anyMatch(code ->
                "OEM".equals(code.type()) && "A2058850123".equals(code.value())));
        assertTrue(result.evidence().codeCandidates().stream().anyMatch(candidate ->
                candidate.provenance() != null && candidate.provenance().startsWith("spec_block:")));
        assertTrue(result.evidence().dimensionStrategyHits().getOrDefault("spec_table", 0) > 0);
    }
}
