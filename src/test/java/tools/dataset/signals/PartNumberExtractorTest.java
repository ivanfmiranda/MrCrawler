package tools.dataset.signals;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartNumberExtractorTest {
    private final PartNumberExtractor extractor = new PartNumberExtractor();

    @Test
    void shouldExtractOemSpacedAndCompactCodes() {
        String text = "Aplicação: código OEM 6Q0 407 151, A2058850123 e referência 8V0853651.";

        List<String> detected = extractor.extract(text);

        assertEquals(List.of("6Q0407151", "A2058850123", "8V0853651"), detected);
    }

    @Test
    void shouldExtractAftermarketCodes() {
        String text = "Compatível com BOSCH 0986AF1234, SKF VKBA 3650 e TRW JTS123.";

        List<String> detected = extractor.extract(text);

        assertEquals(List.of("BOSCH 0986AF1234", "SKF VKBA3650", "TRW JTS123"), detected);
    }

    @Test
    void shouldExtractLabeledCodesAndDeduplicate() {
        String text = "COD: ABC-1234 REF: abc 1234 SKU: ABC1234";

        List<String> detected = extractor.extract(text);

        assertEquals(List.of("ABC1234"), detected);
    }

    @Test
    void shouldIgnorePricesYearsUrlsAndShortTokens() {
        String text = "R$ 1.299,90 anos 2016 2017 https://example.com telefone (41) 99870-0369 COD: A12 PN: 2016 REF: 12-34";

        List<String> detected = extractor.extract(text);

        assertTrue(detected.isEmpty());
    }
}
