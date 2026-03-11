package com.example.autocrawlerdatasetgenerator.core;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class HtmlMainContentExtractor implements ContentExtractorPlugin {
    @Override
    public String id() {
        return "html-main";
    }

    @Override
    public boolean supports(String url, String contentType, String body) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (ct.isBlank()) {
            return true;
        }
        return ct.contains("text/html") || ct.contains("application/xhtml+xml");
    }

    @Override
    public ExtractedPage extract(String baseUrl, String html, String contentType) {
        Document doc = Jsoup.parse(html == null ? "" : html, baseUrl);
        doc.select("script, style, noscript, svg").remove();

        Element main;
        if (isGithubHost(baseUrl)) {
            main = firstNonNull(
                    doc.selectFirst("article.markdown-body"),
                    doc.selectFirst("div#readme article"),
                    doc.selectFirst("div#readme article.markdown-body")
            );
        } else {
            main = firstNonNull(
                    doc.selectFirst("article"),
                    doc.selectFirst("main"),
                    doc.selectFirst("[role=main]"),
                    doc.selectFirst("#content"),
                    doc.selectFirst("[data-testid=content]"),
                    doc.selectFirst(".help-content"),
                    doc.selectFirst(".app-content"),
                    doc.selectFirst(".topic-content"),
                    doc.selectFirst(".sap-doc-page"),
                    doc.selectFirst(".sap-doc__content"),
                    doc.selectFirst("section"),
                    doc.body()
            );
        }

        if (main != null) {
            main.select("nav, header, footer, script, style, noscript, svg, aside").remove();
            main.select(
                    "form, button, input, textarea, select,"
                            + " .Header, .footer, .gh-header, .UnderlineNav,"
                            + " .Box-header, .Box-footer, .flash, .application-main .js-notice"
            ).remove();
        }

        String title = doc.title() == null ? "" : normalizeWhitespace(doc.title());
        String text = main == null ? "" : normalizeWhitespace(main.text());

        Set<String> links = new HashSet<>();
        for (Element anchor : doc.select("a[href]")) {
            String href = anchor.absUrl("href");
            if (href == null || href.isBlank()) {
                continue;
            }
            if (isHttp(href)) {
                links.add(stripFragment(href));
            }
        }
        return new ExtractedPage(title, text, links);
    }

    private static boolean isGithubHost(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            return host != null && host.toLowerCase(Locale.ROOT).endsWith("github.com");
        } catch (Exception e) {
            return false;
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

    @SafeVarargs
    private static <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
