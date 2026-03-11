package com.example.autocrawlerdatasetgenerator.core;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.zip.GZIPInputStream;

public class SitemapSeeder {
    private static final int MAX_SITEMAP_DEPTH = 4;

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public Set<String> discover(
            List<String> seeds,
            UrlCanonicalizer canonicalizer,
            boolean sameHostOnly,
            Set<String> allowedHosts,
            CrawlStats stats,
            int maxDiscoveredUrls
    ) {
        if (seeds == null || seeds.isEmpty() || maxDiscoveredUrls <= 0) {
            return Set.of();
        }

        Set<String> discovered = new LinkedHashSet<>();
        Set<String> visitedSitemaps = new HashSet<>();
        for (String root : extractRoots(seeds)) {
            if (discovered.size() >= maxDiscoveredUrls) {
                break;
            }

            Set<String> sitemapUrls = discoverSitemapUrls(root, stats);
            for (String sitemapUrl : sitemapUrls) {
                if (discovered.size() >= maxDiscoveredUrls) {
                    break;
                }
                crawlSitemap(
                        sitemapUrl,
                        canonicalizer,
                        sameHostOnly,
                        allowedHosts,
                        maxDiscoveredUrls,
                        visitedSitemaps,
                        discovered
                );
            }
        }
        return discovered;
    }

    private void crawlSitemap(
            String sitemapUrl,
            UrlCanonicalizer canonicalizer,
            boolean sameHostOnly,
            Set<String> allowedHosts,
            int maxDiscoveredUrls,
            Set<String> visitedSitemaps,
            Set<String> discovered
    ) {
        Queue<SitemapTask> queue = new ArrayDeque<>();
        queue.add(new SitemapTask(sitemapUrl, 0));

        while (!queue.isEmpty() && discovered.size() < maxDiscoveredUrls) {
            SitemapTask current = queue.poll();
            if (current == null || current.depth() > MAX_SITEMAP_DEPTH) {
                continue;
            }

            String normalizedSitemap = normalizeSitemapUrl(current.url());
            if (normalizedSitemap.isBlank() || !visitedSitemaps.add(normalizedSitemap)) {
                continue;
            }

            String body = fetchText(normalizedSitemap);
            if (body.isBlank()) {
                continue;
            }

            Document xml = Jsoup.parse(body, "", Parser.xmlParser());
            for (Element loc : xml.select("loc")) {
                if (discovered.size() >= maxDiscoveredUrls) {
                    break;
                }
                String locValue = loc.text().trim();
                if (locValue.isBlank()) {
                    continue;
                }

                String parentTag = loc.parent() == null
                        ? ""
                        : loc.parent().tagName().toLowerCase(Locale.ROOT);

                if (isSitemapTag(parentTag)) {
                    queue.add(new SitemapTask(locValue, current.depth() + 1));
                    continue;
                }

                if (!isUrlTag(parentTag)) {
                    continue;
                }

                String canonicalUrl = canonicalizer.canonicalize(locValue);
                if (canonicalUrl.isBlank()) {
                    continue;
                }

                if (sameHostOnly) {
                    String host = canonicalizer.hostOf(canonicalUrl);
                    if (host.isBlank() || !allowedHosts.contains(host)) {
                        continue;
                    }
                }

                discovered.add(canonicalUrl);
            }
        }
    }

    private Set<String> discoverSitemapUrls(String root, CrawlStats stats) {
        Set<String> urls = new LinkedHashSet<>();
        if (stats != null) {
            stats.incrementRobotsFetched();
        }
        String robotsBody = fetchText(root + "/robots.txt");
        if (!robotsBody.isBlank()) {
            String[] lines = robotsBody.split("\\R");
            for (String line : lines) {
                if (line == null) {
                    continue;
                }
                String trimmed = line.trim();
                int commentStart = trimmed.indexOf('#');
                if (commentStart >= 0) {
                    trimmed = trimmed.substring(0, commentStart).trim();
                }
                if (trimmed.isBlank()) {
                    continue;
                }
                String lower = trimmed.toLowerCase(Locale.ROOT);
                if (!lower.startsWith("sitemap:")) {
                    continue;
                }
                String sitemapUrl = trimmed.substring("sitemap:".length()).trim();
                if (!sitemapUrl.isBlank()) {
                    urls.add(sitemapUrl);
                }
            }
        }

        if (urls.isEmpty()) {
            urls.add(root + "/sitemap.xml");
        }
        if (stats != null) {
            stats.addSitemapsFound(urls.size());
        }
        return urls;
    }

    private Set<String> extractRoots(List<String> seeds) {
        Set<String> roots = new LinkedHashSet<>();
        for (String seed : seeds) {
            try {
                URI uri = URI.create(seed);
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
                if (scheme.isBlank() || host.isBlank()) {
                    continue;
                }
                int port = uri.getPort();
                String authority = port < 0 ? host : host + ":" + port;
                roots.add(scheme + "://" + authority);
            } catch (Exception ignored) {
            }
        }
        return roots;
    }

    private String fetchText(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", PageFetcher.USER_AGENT)
                    .header("Accept", "application/xml, text/xml, text/plain;q=0.8, */*;q=0.5")
                    .header("Accept-Encoding", "gzip")
                    .GET()
                    .build();

            HttpResponse<byte[]> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofByteArray()
            );

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return "";
            }
            byte[] body = response.body();
            if (body == null || body.length == 0) {
                return "";
            }

            String contentEncoding = response.headers()
                    .firstValue("content-encoding")
                    .orElse("");
            if (isGzipContent(url, contentEncoding)) {
                byte[] inflated = inflateGzip(body);
                return inflated.length == 0 ? "" : new String(inflated, StandardCharsets.UTF_8);
            }
            return new String(body, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean isGzipContent(String url, String contentEncoding) {
        String encoding = contentEncoding == null ? "" : contentEncoding.toLowerCase(Locale.ROOT);
        if (encoding.contains("gzip")) {
            return true;
        }
        return url != null && url.toLowerCase(Locale.ROOT).endsWith(".gz");
    }

    private static byte[] inflateGzip(byte[] compressed) {
        try (
                ByteArrayInputStream in = new ByteArrayInputStream(compressed);
                GZIPInputStream gzip = new GZIPInputStream(in);
                ByteArrayOutputStream out = new ByteArrayOutputStream()
        ) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = gzip.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static String normalizeSitemapUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return "";
            }
            return new URI(
                    uri.getScheme().toLowerCase(Locale.ROOT),
                    uri.getAuthority() == null ? null : uri.getAuthority().toLowerCase(Locale.ROOT),
                    uri.getPath(),
                    uri.getQuery(),
                    null
            ).toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean isSitemapTag(String tagName) {
        return tagName.equals("sitemap") || tagName.endsWith(":sitemap");
    }

    private static boolean isUrlTag(String tagName) {
        return tagName.equals("url") || tagName.endsWith(":url");
    }

    private record SitemapTask(String url, int depth) {
    }
}
