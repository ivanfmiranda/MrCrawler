package com.example.autocrawlerdatasetgenerator.core;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UrlCanonicalizer {
    private static final Set<String> DEFAULT_BLOCKED_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".ico", ".bmp", ".tiff",
            ".css", ".js", ".mjs", ".map",
            ".woff", ".woff2", ".ttf", ".otf", ".eot",
            ".mp3", ".wav", ".ogg", ".mp4", ".avi", ".mov", ".wmv", ".webm",
            ".zip", ".rar", ".7z", ".tar", ".gz",
            ".pdf", ".doc", ".docx", ".ppt", ".pptx", ".xls", ".xlsx",
            ".rss", ".atom"
    );
    private static final Set<String> PAGINATION_QUERY_KEYS = Set.of(
            "page", "p", "pg", "pageno", "paged", "offset", "start"
    );
    private static final Set<String> NOISE_QUERY_KEYS = Set.of(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "gclid", "fbclid", "ref", "ref_src", "source", "session", "sid",
            "q", "query", "search", "sort", "order", "filter", "filters"
    );
    private static final Set<String> PRODUCT_ID_QUERY_KEYS = Set.of(
            "id", "pid", "product", "productid", "product_id",
            "item", "itemid", "item_id", "sku", "part", "partno",
            "partnumber", "pn", "code", "codigo", "cod"
    );
    private static final Pattern PAGINATION_PATH_PATTERN =
            Pattern.compile(".*/page/(\\d+)(?:/.*)?$", Pattern.CASE_INSENSITIVE);

    private final Set<String> allowedQueryParameters;
    private final boolean dropQueryParameters;
    private final boolean stripTrailingSlash;
    private final Set<String> blockedExtensions;
    private final boolean dropPaginationPages;

    public UrlCanonicalizer(List<String> allowedQueryParameters, boolean dropQueryParameters) {
        this(
                normalizeQueryKeys(allowedQueryParameters),
                dropQueryParameters,
                true,
                DEFAULT_BLOCKED_EXTENSIONS,
                true
        );
    }

    public UrlCanonicalizer(
            Set<String> allowedQueryParameters,
            boolean dropQueryParameters,
            boolean stripTrailingSlash,
            Set<String> blockedExtensions,
            boolean dropPaginationPages
    ) {
        this.allowedQueryParameters = allowedQueryParameters == null
                ? Set.of()
                : Set.copyOf(allowedQueryParameters);
        this.dropQueryParameters = dropQueryParameters;
        this.stripTrailingSlash = stripTrailingSlash;
        this.blockedExtensions = blockedExtensions == null
                ? DEFAULT_BLOCKED_EXTENSIONS
                : Set.copyOf(blockedExtensions);
        this.dropPaginationPages = dropPaginationPages;
    }

    public String canonicalize(String rawUrl) {
        return canonicalizeDetailed(rawUrl).canonicalUrl();
    }

    public CanonicalizationResult canonicalizeDetailed(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return CanonicalizationResult.rejected(Reason.EMPTY_URL);
        }

        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return CanonicalizationResult.rejected(Reason.UNSUPPORTED_SCHEME);
            }

            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (host.isBlank()) {
                return CanonicalizationResult.rejected(Reason.MISSING_HOST);
            }

            String normalizedPath = normalizePath(uri.getPath(), stripTrailingSlash);
            if (isBlockedAssetPath(normalizedPath)) {
                return CanonicalizationResult.rejected(Reason.BLOCKED_ASSET);
            }
            if (dropPaginationPages && isPaginationPath(normalizedPath)) {
                return CanonicalizationResult.rejected(Reason.PAGINATION_TRAP);
            }

            QueryNormalization normalizedQuery = normalizeQuery(uri.getRawQuery());
            if (normalizedQuery.rejectUrl()) {
                return CanonicalizationResult.rejected(Reason.PAGINATION_TRAP);
            }

            int port = uri.getPort();
            String authority = defaultPort(scheme, port) ? host : host + ":" + port;
            URI normalized = new URI(
                    scheme,
                    authority,
                    normalizedPath,
                    normalizedQuery.query(),
                    null
            );
            return CanonicalizationResult.accepted(normalized.toString());
        } catch (Exception e) {
            return CanonicalizationResult.rejected(Reason.INVALID_URI);
        }
    }

    public String hostOf(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }
        try {
            URI uri = URI.create(rawUrl);
            return uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    private QueryNormalization normalizeQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return QueryNormalization.none();
        }
        boolean dropAllQuery = dropQueryParameters && allowedQueryParameters.isEmpty();

        List<QueryPair> kept = new ArrayList<>();
        String[] parts = rawQuery.split("&");
        for (String part : parts) {
            if (part == null || part.isBlank()) {
                continue;
            }
            int idx = part.indexOf('=');
            String rawKey = idx >= 0 ? part.substring(0, idx) : part;
            String rawVal = idx >= 0 ? part.substring(idx + 1) : "";
            String key = decodeComponent(rawKey).trim().toLowerCase(Locale.ROOT);
            String value = decodeComponent(rawVal).trim();
            if (key.isBlank()) {
                continue;
            }

            if (dropPaginationPages && isPaginationQuery(key, value)) {
                return QueryNormalization.reject();
            }

            if (dropAllQuery) {
                if (isProductIdentityQueryKey(key)) {
                    kept.add(new QueryPair(key, value));
                }
                continue;
            }
            if (isNoiseQueryKey(key) && !allowedQueryParameters.contains(key)) {
                continue;
            }
            if (shouldDropQueryKey(key)) {
                continue;
            }
            kept.add(new QueryPair(key, value));
        }

        if (kept.isEmpty()) {
            return QueryNormalization.none();
        }

        kept.sort(Comparator.comparing(QueryPair::key).thenComparing(QueryPair::value));
        StringBuilder query = new StringBuilder();
        for (QueryPair pair : kept) {
            if (query.length() > 0) {
                query.append('&');
            }
            query.append(encodeComponent(pair.key()));
            if (!pair.value().isBlank()) {
                query.append('=').append(encodeComponent(pair.value()));
            }
        }
        return QueryNormalization.keep(query.isEmpty() ? null : query.toString());
    }

    private boolean shouldDropQueryKey(String key) {
        if (isProductIdentityQueryKey(key)) {
            return false;
        }
        if (dropQueryParameters) {
            return !allowedQueryParameters.contains(key);
        }
        if (allowedQueryParameters.isEmpty()) {
            return false;
        }
        return !allowedQueryParameters.contains(key);
    }

    private static boolean isNoiseQueryKey(String key) {
        return NOISE_QUERY_KEYS.contains(key);
    }

    private static boolean isProductIdentityQueryKey(String key) {
        return PRODUCT_ID_QUERY_KEYS.contains(key);
    }

    private static boolean isPaginationQuery(String key, String value) {
        if (!PAGINATION_QUERY_KEYS.contains(key)) {
            return false;
        }
        if (value == null || value.isBlank()) {
            return false;
        }
        long numeric = parsePositiveLong(value);
        if (numeric > 1L) {
            return true;
        }
        return numeric < 0L;
    }

    private static boolean isPaginationPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        Matcher matcher = PAGINATION_PATH_PATTERN.matcher(path);
        if (!matcher.matches()) {
            return false;
        }
        long page = parsePositiveLong(matcher.group(1));
        return page > 1L;
    }

    private static long parsePositiveLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (Exception e) {
            return -1L;
        }
    }

    private static String normalizePath(String rawPath, boolean stripTrailingSlash) {
        String path = rawPath == null || rawPath.isBlank() ? "/" : rawPath.trim();
        path = path.replaceAll("/{2,}", "/");

        try {
            path = new URI(null, null, path, null).normalize().getPath();
        } catch (Exception ignored) {
        }

        if (path == null || path.isBlank()) {
            return "/";
        }
        if (!path.startsWith("/")) {
            path = "/" + path;
        }

        if (stripTrailingSlash && path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }

    private boolean isBlockedAssetPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        String normalizedPath = stripTrailingSlash
                ? trimTrailingSlash(path.toLowerCase(Locale.ROOT))
                : path.toLowerCase(Locale.ROOT);
        for (String extension : blockedExtensions) {
            if (normalizedPath.endsWith(extension)) {
                return true;
            }
        }
        return false;
    }

    private static boolean defaultPort(String scheme, int port) {
        if (port < 0) {
            return true;
        }
        return ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
    }

    private static Set<String> normalizeQueryKeys(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return Set.of();
        }
        Set<String> out = new HashSet<>();
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            String normalized = key.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static String decodeComponent(String input) {
        try {
            return URLDecoder.decode(input, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return input;
        }
    }

    private static String encodeComponent(String input) {
        try {
            return URLEncoder.encode(input, StandardCharsets.UTF_8)
                    .replace("+", "%20");
        } catch (Exception e) {
            return input;
        }
    }

    private static String trimTrailingSlash(String path) {
        String out = path;
        while (out.length() > 1 && out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    private record QueryPair(String key, String value) {
    }

    private record QueryNormalization(String query, boolean rejectUrl) {
        static QueryNormalization none() {
            return new QueryNormalization(null, false);
        }

        static QueryNormalization keep(String query) {
            return new QueryNormalization(query, false);
        }

        static QueryNormalization reject() {
            return new QueryNormalization(null, true);
        }
    }

    public enum Reason {
        OK,
        EMPTY_URL,
        UNSUPPORTED_SCHEME,
        MISSING_HOST,
        INVALID_URI,
        BLOCKED_ASSET,
        PAGINATION_TRAP
    }

    public record CanonicalizationResult(String canonicalUrl, Reason reason) {
        public static CanonicalizationResult accepted(String canonicalUrl) {
            return new CanonicalizationResult(canonicalUrl, Reason.OK);
        }

        public static CanonicalizationResult rejected(Reason reason) {
            return new CanonicalizationResult("", reason);
        }

        public boolean accepted() {
            return reason == Reason.OK && canonicalUrl != null && !canonicalUrl.isBlank();
        }
    }
}
