package tools.dataset.product;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DimensionsParserTest {
    private final DimensionsParser parser = new DimensionsParser();

    @Test
    void shouldParsePtBrDecimalAndUnits() {
        ProductDimensions dims = parser.parse("Medidas: 10 x 20 x 30 cm. Peso: 1,2 kg");
        assertEquals(100, dims.lengthMm());
        assertEquals(200, dims.widthMm());
        assertEquals(300, dims.heightMm());
        assertEquals(1200, dims.weightG());
        assertTrue(dims.isThreeDimensional());
    }

    @Test
    void shouldParseLabeledDimensions() {
        ProductDimensions dims = parser.parse("Altura: 45 mm Largura: 12 cm Comprimento: 0,5 m");
        assertEquals(500, dims.lengthMm());
        assertEquals(120, dims.widthMm());
        assertEquals(45, dims.heightMm());
    }

    @Test
    void shouldHandleTwoDimensionalFormat() {
        ProductDimensions dims = parser.parse("Tamanho 12x8cm");
        assertEquals(120, dims.lengthMm());
        assertEquals(80, dims.widthMm());
        assertNull(dims.heightMm());
    }
}
