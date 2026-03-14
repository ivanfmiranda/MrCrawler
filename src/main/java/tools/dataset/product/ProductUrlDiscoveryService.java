package tools.dataset.product;

import com.example.autocrawlerdatasetgenerator.core.UrlCanonicalizer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class ProductUrlDiscoveryService {
    private static final double MIN_ACCEPT_SCORE = 0.50d;
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?i)R\\$\\s*\\d|\\d{1,3}(?:\\.\\d{3})*,\\d{2}");
    private static final Pattern OEM_PART_SLUG_PATTERN = Pattern.compile(".*/oem-parts/[^/?#]*[a-z0-9]{4,}[^/?#]*$");
    private static final Set<String> PRODUCT_URL_HINTS = Set.of(
            "/produto", "/product", "/p/", "/item", "sku=", "/loja/", "/peca", "/autopeca", "/dp/", "/oem-parts/", "/p-sale-"
    );
    private static final Set<String> CATEGORY_URL_HINTS = Set.of(
            "/categoria", "/categorias", "/departamento", "/busca", "/search", "/catalog", "/tag/", "/marcas"
    );
    private static final Set<String> NEGATIVE_URL_HINTS = Set.of(
            "/login", "/conta", "/cadastro", "/checkout", "/cart", "/carrinho", "/politica", "/termos"
    );
    private static final Set<String> PRODUCT_TEXT_HINTS = Set.of(
            "comprar", "detalhes", "ver detalhes", "adicionar", "saiba mais", "confira"
    );
    private static final Set<String> NAV_TEXT_HINTS = Set.of(
            "home", "inicio", "categoria", "categorias", "menu", "blog", "contato", "login"
    );

    private final UrlCanonicalizer canonicalizer;

    public ProductUrlDiscoveryService() {
        this(new UrlCanonicalizer(List.of("sku", "id", "product", "produto", "mpn", "oem"), false));
    }

    public ProductUrlDiscoveryService(UrlCanonicalizer canonicalizer) {
        this.canonicalizer = canonicalizer == null
                ? new UrlCanonicalizer(List.of("sku", "id", "product", "produto", "mpn", "oem"), false)
                : canonicalizer;
    }

    public List<ProductUrlCandidate> discover(String sourceUrl, String html) {
        String safeSourceUrl = DatasetTextHeuristics.safe(sourceUrl);
        String safeHtml = DatasetTextHeuristics.safe(html);
        if (safeHtml.isBlank()) {
            return List.of();
        }

        Document document = Jsoup.parse(safeHtml, safeSourceUrl);
        Elements anchors = document.select("a[href]");
        if (anchors.isEmpty()) {
            return List.of();
        }

        LinkedHashMap<String, ProductUrlCandidate> byCanonical = new LinkedHashMap<>();
        for (Element anchor : anchors) {
            String href = DatasetTextHeuristics.safe(anchor.absUrl("href"));
            if (href.isBlank()) {
                continue;
            }
            String canonicalUrl = canonicalizeUrl(href);
            if (canonicalUrl.isBlank()) {
                continue;
            }

            Score score = scoreCandidate(canonicalUrl, anchor);
            if (score.value() < MIN_ACCEPT_SCORE) {
                continue;
            }

            ProductUrlCandidate candidate = new ProductUrlCandidate(
                    safeSourceUrl,
                    href,
                    canonicalUrl,
                    DatasetTextHeuristics.compactWhitespace(anchor.text()),
                    round3(score.value()),
                    score.reasons()
            );
            String dedupeKey = schemeInsensitiveKey(canonicalUrl);
            ProductUrlCandidate current = byCanonical.get(dedupeKey);
            if (current == null || candidate.score() > current.score()) {
                byCanonical.put(dedupeKey, candidate);
            }
        }

        List<ProductUrlCandidate> out = new ArrayList<>(byCanonical.values());
        out.sort(Comparator
                .comparingDouble(ProductUrlCandidate::score).reversed()
                .thenComparing(ProductUrlCandidate::canonicalUrl)
                .thenComparing(ProductUrlCandidate::anchorText));
        return List.copyOf(out);
    }

    public String canonicalizeUrl(String rawUrl) {
        UrlCanonicalizer.CanonicalizationResult result = canonicalizer.canonicalizeDetailed(rawUrl);
        if (result == null || !result.accepted()) {
            return "";
        }
        return stripTrailingSlash(result.canonicalUrl());
    }

    private Score scoreCandidate(String canonicalUrl, Element anchor) {
        String url = canonicalUrl.toLowerCase(Locale.ROOT);
        String text = DatasetTextHeuristics.normalizeForSearch(anchor == null ? "" : anchor.text());
        String context = anchor == null ? "" : DatasetTextHeuristics.normalizeForSearch(anchor.parent() == null ? "" : anchor.parent().text());

        double score = 0.10d;
        LinkedHashSet<String> reasons = new LinkedHashSet<>();
        boolean hasProductUrlHint = false;
        boolean hasCategoryUrlHint = false;
        boolean hasNegativeUrlHint = false;

        for (String hint : PRODUCT_URL_HINTS) {
            if (url.contains(hint)) {
                score += 0.40d;
                reasons.add("url_product_hint");
                hasProductUrlHint = true;
                break;
            }
        }

        for (String hint : PRODUCT_TEXT_HINTS) {
            if (text.contains(hint)) {
                score += 0.25d;
                reasons.add("anchor_product_text");
                break;
            }
        }

        if (PRICE_PATTERN.matcher(context).find()) {
            score += 0.20d;
            reasons.add("price_context");
        }

        for (String hint : CATEGORY_URL_HINTS) {
            if (url.contains(hint)) {
                score -= 0.20d;
                reasons.add("url_category_hint");
                hasCategoryUrlHint = true;
                break;
            }
        }

        for (String hint : NEGATIVE_URL_HINTS) {
            if (url.contains(hint)) {
                score -= 0.40d;
                reasons.add("url_negative_hint");
                hasNegativeUrlHint = true;
                break;
            }
        }

        if (hasProductUrlHint && !hasCategoryUrlHint && !hasNegativeUrlHint) {
            score += 0.10d;
            reasons.add("url_primary_signal");
        }

        if (OEM_PART_SLUG_PATTERN.matcher(url).matches()) {
            score += 0.30d;
            reasons.add("oem_parts_slug");
        }

        if (isLikelyProductTitle(text)) {
            score += 0.10d;
            reasons.add("anchor_title_like");
        }

        if (isLikelyCategoryPath(url)) {
            score -= 0.20d;
            reasons.add("category_path_shape");
        }

        if (text.isBlank() && (anchor == null || anchor.childrenSize() == 0)) {
            score -= 0.05d;
        }

        if (url.contains("?sku=") || url.contains("&sku=")) {
            score += 0.20d;
            reasons.add("query_sku_hint");
        }

        return new Score(clamp(score), List.copyOf(reasons));
    }

    private static String stripTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        if (url.endsWith("/") && url.length() > "https://a".length()) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }

    private static String schemeInsensitiveKey(String canonicalUrl) {
        String safe = DatasetTextHeuristics.safe(canonicalUrl).trim().toLowerCase(Locale.ROOT);
        if (safe.startsWith("http://")) {
            safe = safe.substring("http://".length());
        } else if (safe.startsWith("https://")) {
            safe = safe.substring("https://".length());
        }
        return safe;
    }

    private static double clamp(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, value));
    }

    private static double round3(double value) {
        return Math.round(value * 1000d) / 1000d;
    }

    private static boolean isLikelyCategoryPath(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        int schemeIdx = url.indexOf("://");
        int pathIdx = schemeIdx >= 0 ? url.indexOf('/', schemeIdx + 3) : url.indexOf('/');
        if (pathIdx < 0 || pathIdx >= url.length() - 1) {
            return false;
        }
        String path = url.substring(pathIdx);
        if (path.startsWith("/oem-parts/") || path.startsWith("/p-sale-")) {
            return false;
        }
        if (path.indexOf('/', 1) >= 0) {
            return false;
        }
        return path.matches("/[a-z0-9-]{3,40}");
    }

    private static boolean isLikelyProductTitle(String normalizedText) {
        if (normalizedText == null || normalizedText.isBlank()) {
            return false;
        }
        String text = normalizedText.trim();
        if (text.length() < 12) {
            return false;
        }
        int wordCount = text.split("\\s+").length;
        if (wordCount < 2) {
            return false;
        }
        for (String hint : NAV_TEXT_HINTS) {
            if (text.equals(hint)) {
                return false;
            }
        }
        return true;
    }

    private record Score(double value, List<String> reasons) {
    }
}
