package tools.dataset.product;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductPageExtractorTest {

    private final ProductPageExtractor extractor = new ProductPageExtractor();

    @Test
    void shouldParseJsonLdArrayAndGraph() {
        String html = """
                <html>
                <head><title>Fallback title</title></head>
                <body>
                <script type=\"application/ld+json\">
                [
                  {
                    \"@type\":\"Product\",
                    \"name\":\"Amortecedor Dianteiro\",
                    \"brand\":\"SKF\",
                    \"gtin13\":\"7891234567895\",
                    \"sku\":\"ABC-1234\",
                    \"offers\": {\"price\":\"1299,90\",\"priceCurrency\":\"BRL\"},
                    \"height\":\"10 cm\",
                    \"width\":\"20 cm\",
                    \"depth\":\"30 cm\",
                    \"weight\":\"1,2 kg\"
                  }
                ]
                </script>
                <script type=\"application/ld+json\">
                {
                  \"@graph\": [
                    {\"@type\":\"BreadcrumbList\"},
                    {\"@type\":\"Product\",\"mpn\":\"JTS123\",\"brand\":{\"name\":\"TRW\"}}
                  ]
                }
                </script>
                </body>
                </html>
                """;

        ProductEntity entity = extractor.extract("https://store.example/list", "https://store.example/produto/amortecedor", html);

        assertEquals("AMORTECEDOR DIANTEIRO", entity.name().toUpperCase());
        assertEquals("SKF", entity.brand());
        assertNotNull(entity.price());
        assertEquals(1299.9d, entity.price(), 0.001d);
        assertTrue(entity.codes().stream().anyMatch(code -> "GTIN".equals(code.type()) && "7891234567895".equals(code.value())));
        assertTrue(entity.codes().stream().anyMatch(code -> "MPN".equals(code.type()) || "MANUFACTURER".equals(code.type()) || "OEM".equals(code.type())));
        assertEquals(300, entity.dimensions().lengthMm());
        assertEquals(200, entity.dimensions().widthMm());
        assertEquals(100, entity.dimensions().heightMm());
        assertEquals(1200, entity.dimensions().weightG());
        assertTrue(entity.evidence().size() >= 4);
    }
}
