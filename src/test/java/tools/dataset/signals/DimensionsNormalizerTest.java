package tools.dataset.signals;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DimensionsNormalizerTest {
    private final DimensionsNormalizer normalizer = new DimensionsNormalizer();

    @Test
    void shouldNormalizeTripletAndWeightToMetricUnits() {
        String text = "Especificacoes: Medidas 20 x 10 x 5 cm. Peso: 1,2 kg. Embalagem em caixa.";

        DimensionsNormalizer.Dimensions dimensions = normalizer.normalize(text);

        assertEquals(200, dimensions.lengthMm());
        assertEquals(100, dimensions.widthMm());
        assertEquals(50, dimensions.heightMm());
        assertEquals(1200, dimensions.weightG());
        assertEquals("CAIXA", dimensions.packageType());
        assertEquals("spec_table", dimensions.source());
        assertTrue(dimensions.isComplete());
    }

    @Test
    void shouldNormalizeLabeledDimensions() {
        String text = "Comprimento: 85 mm Largura: 25 mm Altura: 25 mm Peso: 60 g";

        DimensionsNormalizer.Dimensions dimensions = normalizer.normalize(text);

        assertEquals(85, dimensions.lengthMm());
        assertEquals(25, dimensions.widthMm());
        assertEquals(25, dimensions.heightMm());
        assertEquals(60, dimensions.weightG());
        assertTrue(dimensions.hasAnyValue());
        assertTrue(dimensions.isComplete());
    }

    @Test
    void shouldReturnEmptyForNoiseOnly() {
        String text = "R$ 1.299,90 ano 2016/2017 contato https://example.com";

        DimensionsNormalizer.Dimensions dimensions = normalizer.normalize(text);

        assertFalse(dimensions.hasAnyValue());
    }
}
