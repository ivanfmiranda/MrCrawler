package tools.dataset.product;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductEntityTest {

    @Test
    void readyShouldAcceptWeightPlusTwoDimensionsWithUsefulCodeAndJsonLd() {
        ProductEntity entity = new ProductEntity(
                "prod_x",
                "https://shop.example/source",
                "https://shop.example/p",
                "Amortecedor",
                "SKF",
                "",
                null,
                "",
                List.of(),
                List.of(new ProductCode("OEM", "A2058850123", "SKF", 0.9d, "jsonld:oem")),
                new ProductDimensions(100, 200, null, 1200, "jsonld", 0.9d),
                List.of(new SourceEvidence("code", "jsonld", "oem", "A2058850123", 0.9d, "https://shop.example/p")),
                false,
                0.8d
        );

        assertTrue(entity.readyMarketplaceMl());
    }

    @Test
    void readyShouldFailWithoutUsefulCode() {
        ProductEntity entity = new ProductEntity(
                "prod_x",
                "https://shop.example/source",
                "https://shop.example/p",
                "Amortecedor",
                "SKF",
                "",
                null,
                "",
                List.of(),
                List.of(),
                new ProductDimensions(100, 200, 300, 1200, "jsonld", 0.9d),
                List.of(new SourceEvidence("dimension", "jsonld", "dimensions", "100x200x300", 0.9d, "https://shop.example/p")),
                false,
                0.8d
        );

        assertFalse(entity.readyMarketplaceMl());
    }
}
