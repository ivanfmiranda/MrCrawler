package com.example.autocrawlerdatasetgenerator.core;

import java.net.URI;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PlainTextContentExtractor implements ContentExtractorPlugin {
    private static final Pattern MARKDOWN_LINK_PATTERN = Pattern.compile("\\[[^\\]]+\\]\\(([^)]+)\\)");

    @Override
    public String id() {
        return "plain-text";
    }

    @Override
    public boolean supports(String url, String contentType, String body) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        String u = url == null ? "" : url.toLowerCase(Locale.ROOT);
        return ct.startsWith("text/plain")
                || ct.startsWith("text/markdown")
                || ct.startsWith("text/x-markdown")
                || u.contains("raw.githubusercontent.com")
                || (u.endsWith(".md") && !ct.contains("text/html"));
    }

    @Override
    public ExtractedPage extract(String url, String body, String contentType) {
        String source = body == null ? "" : body;
        String title = extractMarkdownTitle(source);
        if (title.isBlank()) {
            title = fileNameFromUrl(url);
        }

        Set<String> links = new HashSet<>();
        Matcher matcher = MARKDOWN_LINK_PATTERN.matcher(source);
        while (matcher.find()) {
            String rawLink = sanitizeMarkdownLinkTarget(matcher.group(1));
            if (rawLink.isBlank()) {
                continue;
            }
            String resolved = resolveLink(url, rawLink);
            if (isHttp(resolved)) {
                links.add(stripFragment(resolved));
            }
        }

        return new ExtractedPage(
                normalizeWhitespace(title),
                normalizeWhitespace(source),
                links
        );
    }

    private static String extractMarkdownTitle(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String[] lines = text.split("\\R");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                String candidate = trimmed.replaceFirst("^#+\\s*", "").trim();
                if (candidate.startsWith("![")) {
                    candidate = candidate.replaceAll("^!\\[[^\\]]*\\]\\([^)]*\\)\\s*", "").trim();
                    if (candidate.isBlank()) {
                        continue;
                    }
                }
                candidate = candidate.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", "").trim();
                candidate = candidate.replaceAll("\\[([^\\]]+)\\]\\(([^)]+)\\)", "$1").trim();
                if (!candidate.isBlank()) {
                    return candidate;
                }
            }
        }
        return "";
    }

    private static String fileNameFromUrl(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (path == null || path.isBlank()) {
                return url == null ? "" : url;
            }
            int lastSlash = path.lastIndexOf('/');
            String name = lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
            return name.isBlank() ? path : name;
        } catch (Exception e) {
            return url == null ? "" : url;
        }
    }

    private static String sanitizeMarkdownLinkTarget(String rawLink) {
        String sanitized = rawLink == null ? "" : rawLink.trim();
        if (sanitized.startsWith("<") && sanitized.endsWith(">") && sanitized.length() > 1) {
            sanitized = sanitized.substring(1, sanitized.length() - 1).trim();
        }
        int titleSeparator = sanitized.indexOf(" \"");
        if (titleSeparator > 0) {
            sanitized = sanitized.substring(0, titleSeparator).trim();
        }
        return sanitized;
    }

    private static String resolveLink(String baseUrl, String href) {
        try {
            URI base = URI.create(baseUrl);
            URI resolved = base.resolve(href);
            return resolved.toString();
        } catch (Exception e) {
            return href;
        }
    }

    private static String normalizeWhitespace(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }

    private static boolean isHttp(String url) {
        return url.startsWith("http://") || url.startsWith("https://");
    }

    private static String stripFragment(String url) {
        try {
            URI uri = URI.create(url);
            return new URI(
                    uri.getScheme(),
                    uri.getAuthority(),
                    uri.getPath(),
                    uri.getQuery(),
                    null
            ).toString();
        } catch (Exception e) {
            return url;
        }
    }
}
