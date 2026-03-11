package tools.dataset.product;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductUrlDiscoveryServiceTest {
    private final ProductUrlDiscoveryService service = new ProductUrlDiscoveryService();

    @Test
    void shouldCanonicalizeAndDedupeProductUrls() {
        String html = """
                <html><body>
                  <a href=\"https://shop.example/produto/amortecedor?utm_source=ads&id=10\">Comprar agora</a>
                  <a href=\"http://shop.example/produto/amortecedor/?id=10&utm_campaign=x\">Detalhes</a>
                  <a href=\"https://shop.example/categoria/suspensao\">Categoria</a>
                </body></html>
                """;

        List<ProductUrlCandidate> candidates = service.discover("https://shop.example/lista", html);
        assertEquals(1, candidates.size());
        ProductUrlCandidate candidate = candidates.get(0);
        assertTrue(candidate.canonicalUrl().contains("shop.example/produto/amortecedor"));
        assertFalse(candidate.canonicalUrl().contains("utm_"));
        assertTrue(candidate.score() >= 0.55d);
    }

    @Test
    void shouldCanonicalizeAndStripTrailingSlash() {
        String canonical = service.canonicalizeUrl("http://shop.example/produto/xpto/?utm_source=a");
        assertEquals("http://shop.example/produto/xpto", canonical);
    }

    @Test
    void shouldAcceptProductUrlWithTitleLikeAnchorWithoutPriceOrBuyText() {
        String html = """
                <html><body>
                  <a href=\"https://shop.example/produto/amortecedor-dianteiro-civic-2016-2019\">Amortecedor dianteiro Honda Civic 2016 2019</a>
                  <a href=\"https://shop.example/categoria/suspensao\">suspensao</a>
                </body></html>
                """;

        List<ProductUrlCandidate> candidates = service.discover("https://shop.example/lista", html);
        assertEquals(1, candidates.size());
        assertTrue(candidates.get(0).score() >= 0.50d);
        assertTrue(candidates.get(0).reasons().contains("url_primary_signal"));
    }
}
