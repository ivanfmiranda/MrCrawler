package tools.dataset.signals;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartCodesNormalizerTest {
    private final PartCodesNormalizer normalizer = new PartCodesNormalizer();

    @Test
    void shouldNormalizeLabeledAndAftermarketCodes() {
        String text = "OEM: 6Q0 407 151 COD: ABC-1234 SKU: ZZ-9988 "
                + "BOSCH 0986AF1234 SKF VKBA 3650 EAN: 7894900011517 REF: 8V0-853-651";

        List<PartCodesNormalizer.PartCode> codes = normalizer.normalize(text);

        assertTrue(contains(codes, "OEM", "6Q0407151"));
        assertTrue(contains(codes, "SKU_SELLER", "ABC1234"));
        assertTrue(contains(codes, "SKU_SELLER", "ZZ9988"));
        assertTrue(containsWithBrand(codes, "MANUFACTURER", "0986AF1234", "BOSCH"));
        assertTrue(containsWithBrand(codes, "MANUFACTURER", "VKBA3650", "SKF"));
        assertTrue(contains(codes, "EAN", "7894900011517"));
        assertTrue(contains(codes, "CROSS_REF", "8V0853651"));
    }

    @Test
    void shouldIgnoreJunkPatterns() {
        String text = "R$ 1.299,90 telefone (41) 99870-0369 URL https://example.com "
                + "anos 2016 2017 COD: A12 REF: 12-34";

        List<PartCodesNormalizer.PartCode> codes = normalizer.normalize(text);

        assertFalse(codes.stream().anyMatch(code -> "2016".equals(code.value())));
        assertFalse(codes.stream().anyMatch(code -> "129990".equals(code.value())));
        assertFalse(codes.stream().anyMatch(code -> code.value() != null && code.value().startsWith("HTTP")));
    }

    @Test
    void shouldRejectInvalidEanAndKeepOtherUsefulCodes() {
        String text = "EAN: 7891234567890 OEM: A2058850123";

        List<PartCodesNormalizer.PartCode> codes = normalizer.normalize(text);

        assertFalse(contains(codes, "EAN", "7891234567890"));
        assertTrue(contains(codes, "OEM", "A2058850123"));
        assertTrue(codes.stream().anyMatch(PartCodesNormalizer::isUsefulCode));
    }

    private static boolean contains(List<PartCodesNormalizer.PartCode> codes, String type, String value) {
        return codes.stream().anyMatch(code ->
                type.equals(code.type()) && value.equals(code.value())
        );
    }

    private static boolean containsWithBrand(
            List<PartCodesNormalizer.PartCode> codes,
            String type,
            String value,
            String brand
    ) {
        return codes.stream().anyMatch(code ->
                type.equals(code.type()) && value.equals(code.value()) && brand.equals(code.brand())
        );
    }
}
