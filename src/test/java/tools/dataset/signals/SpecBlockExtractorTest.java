package tools.dataset.signals;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpecBlockExtractorTest {
    private final SpecBlockExtractor extractor = new SpecBlockExtractor();

    @Test
    void shouldExtractDimensionsAndCodesFromSpecificationTable() {
        String html = """
                <div class="specifications">
                  <table>
                    <tr><th>Altura</th><td>10 cm</td></tr>
                    <tr><th>Largura</th><td>5 cm</td></tr>
                    <tr><th>Comprimento</th><td>20 cm</td></tr>
                    <tr><th>Peso</th><td>1,2 kg</td></tr>
                    <tr><th>EAN</th><td>7894900011517</td></tr>
                    <tr><th>OEM</th><td>A2058850123</td></tr>
                  </table>
                </div>
                """;

        StructuredSignals signals = extractor.extract(Jsoup.parse(html));

        assertEquals(200, signals.dimensions().lengthMm());
        assertEquals(50, signals.dimensions().widthMm());
        assertEquals(100, signals.dimensions().heightMm());
        assertEquals(1200, signals.dimensions().weightG());
        assertEquals("spec_table", signals.dimensions().source());
        assertTrue(signals.codes().stream().anyMatch(code ->
                "EAN".equals(code.type()) && "7894900011517".equals(code.value())));
        assertTrue(signals.codes().stream().anyMatch(code ->
                "OEM".equals(code.type()) && "A2058850123".equals(code.value())));
        assertTrue(signals.codeStrategyHits().getOrDefault("spec_table", 0) > 0);
        assertTrue(signals.dimensionStrategyHits().getOrDefault("spec_table", 0) > 0);
    }

    @Test
    void shouldExtractCompactDimensionsAndReferenceFromListBlock() {
        String html = """
                <section id="caracteristicas-do-produto">
                  <ul>
                    <li>Medidas: 10x20x5 cm</li>
                    <li>Referência: ABC-1234</li>
                    <li>GTIN: 123456789012</li>
                  </ul>
                </section>
                """;

        StructuredSignals signals = extractor.extract(Jsoup.parse(html));

        assertEquals(100, signals.dimensions().lengthMm());
        assertEquals(200, signals.dimensions().widthMm());
        assertEquals(50, signals.dimensions().heightMm());
        assertTrue(signals.codes().stream().anyMatch(code ->
                "CROSS_REF".equals(code.type()) && "ABC1234".equals(code.value())));
        assertTrue(signals.codes().stream().anyMatch(code ->
                "EAN".equals(code.type()) && "123456789012".equals(code.value())));
    }

    @Test
    void shouldIgnoreNonSpecificationBlocks() {
        String html = """
                <div class="description">
                  Produto premium com garantia e envio rapido.
                </div>
                """;

        StructuredSignals signals = extractor.extract(Jsoup.parse(html));

        assertFalse(signals.dimensions().hasAnyValue());
        assertTrue(signals.codes().isEmpty());
        assertTrue(signals.codeCandidates().isEmpty());
        assertTrue(signals.dimensionCandidates().isEmpty());
    }
}

