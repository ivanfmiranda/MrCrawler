package tools.dataset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class ContentTypeClassifier {
    private static final Set<String> PRODUCT_HINTS = Set.of(
            "r$", "sku", "codigo", "frete", "compativel", "aplicacao", "garantia", "ano", "serve em"
    );
    private static final Set<String> CATEGORY_HINTS = Set.of(
            "categorias", "categoria", "ver mais", "filtrar", "ordenar", "mais vendidos", "lancamentos", "ofertas"
    );
    private static final Set<String> CART_HINTS = Set.of(
            "minha conta", "entrar", "cadastrar", "carrinho", "finalizar compra", "meus pedidos", "checkout"
    );
    private static final Set<String> LEGAL_HINTS = Set.of(
            "politica", "privacidade", "termos", "cnpj", "razao social", "lgpd"
    );
    private static final Set<String> FOOTER_HINTS = Set.of(
            "todos os direitos", "atendimento", "fale conosco", "sac", "enderec", "copyright", "©"
    );

    public ContentType classify(ObjectNode row) {
        if (row == null) {
            return ContentType.UNKNOWN;
        }
        return classify(
                textValue(row.get("title")),
                textValue(row.get("chunk")),
                textValue(row.get("url"))
        );
    }

    public ContentType classify(String title, String chunk, String url) {
        String joined = DatasetTextHeuristics.compactWhitespace(title + " " + chunk + " " + url);
        String normalized = DatasetTextHeuristics.normalizeForSearch(joined);
        String chunkSafe = DatasetTextHeuristics.safe(chunk);

        if (DatasetTextHeuristics.hasStrongTemplateNoise(chunkSafe)) {
            return ContentType.NOISE;
        }
        if (looksLikeProduct(normalized, chunkSafe)) {
            return ContentType.PRODUCT;
        }
        if (DatasetTextHeuristics.containsAny(normalized, CATEGORY_HINTS)) {
            return ContentType.CATEGORY;
        }
        if (DatasetTextHeuristics.containsAny(normalized, CART_HINTS)) {
            return ContentType.CART_CHECKOUT;
        }
        if (DatasetTextHeuristics.containsAny(normalized, LEGAL_HINTS)) {
            return ContentType.LEGAL;
        }
        if (DatasetTextHeuristics.looksLikeMenu(chunkSafe)) {
            return ContentType.NAV;
        }
        if (DatasetTextHeuristics.containsAny(normalized, FOOTER_HINTS) || DatasetTextHeuristics.looksLikeFooter(joined)) {
            return ContentType.FOOTER;
        }
        if (DatasetTextHeuristics.looksLikeArticle(chunkSafe)) {
            return ContentType.ARTICLE;
        }
        if (DatasetTextHeuristics.hasStrongTemplateNoise(joined)) {
            return ContentType.NOISE;
        }
        return ContentType.UNKNOWN;
    }

    private static boolean looksLikeProduct(String normalizedText, String chunk) {
        int score = 0;
        if (DatasetTextHeuristics.containsAny(normalizedText, PRODUCT_HINTS)) {
            score += 2;
        }
        if (DatasetTextHeuristics.hasPrice(chunk)) {
            score++;
        }
        if (DatasetTextHeuristics.hasYear(chunk)) {
            score++;
        }
        if (DatasetTextHeuristics.hasSkuCode(chunk)) {
            score++;
        }
        return score >= 2;
    }

    private static String textValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return "";
        }
        return node.asText("");
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("productHints", PRODUCT_HINTS);
        map.put("categoryHints", CATEGORY_HINTS);
        map.put("cartHints", CART_HINTS);
        map.put("legalHints", LEGAL_HINTS);
        map.put("footerHints", FOOTER_HINTS);
        map.put("menuHeuristic", "DatasetTextHeuristics.looksLikeMenu");
        map.put("noiseHeuristic", "DatasetTextHeuristics.hasStrongTemplateNoise");
        return map;
    }
}
