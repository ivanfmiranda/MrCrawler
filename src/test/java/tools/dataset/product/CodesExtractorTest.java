package tools.dataset.product;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodesExtractorTest {
    private final CodesExtractor extractor = new CodesExtractor();

    @Test
    void shouldExtractLabeledAndAftermarketCodes() {
        String text = "COD: ABC-1234 OEM: A2058850123 BOSCH 0986AF1234 SKF VKBA 3650";
        List<ProductCode> codes = extractor.extract(text, "BOSCH");
        assertTrue(codes.stream().anyMatch(code -> "SKU".equals(code.type()) && "ABC1234".equals(code.value())));
        assertTrue(codes.stream().anyMatch(code -> "OEM".equals(code.type()) && "A2058850123".equals(code.value())));
        assertTrue(codes.stream().anyMatch(code -> "MANUFACTURER".equals(code.type()) && code.value().contains("0986AF1234")));
        assertTrue(codes.stream().anyMatch(code -> "MANUFACTURER".equals(code.type()) && code.value().contains("VKBA3650")));
    }

    @Test
    void shouldValidateGtinChecksum() {
        assertTrue(CodesExtractor.isValidGtin("7891234567895"));
        assertFalse(CodesExtractor.isValidGtin("7891234567890"));
    }

    @Test
    void shouldIgnoreNoiseTokens() {
        String text = "R$ 1.299,90 2016 2017 https://example.com 11 99999-9999";
        List<ProductCode> codes = extractor.extract(text);
        assertTrue(codes.isEmpty());
    }
}
