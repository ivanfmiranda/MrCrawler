package com.example.autocrawlerdatasetgenerator.core;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PageFetcher {
    public static final String USER_AGENT = "AutoCrawlerDatasetGenerator/0.3";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(4);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(8);
    private static final Pattern CHARSET_PATTERN = Pattern.compile("charset=\\s*\"?([A-Za-z0-9_\\-]+)");
    private final ConcurrentHashMap<Integer, HttpClient> clientsByConnectTimeoutMs = new ConcurrentHashMap<>();

    public FetchResult fetch(String url) {
        return fetch(
                url,
                (int) CONNECT_TIMEOUT.toMillis(),
                (int) REQUEST_TIMEOUT.toMillis(),
                (int) READ_TIMEOUT.toMillis()
        );
    }

    public FetchResult fetch(String url, int connectTimeoutMs, int requestTimeoutMs, int readTimeoutMs) {
        long startedAt = System.nanoTime();
        int effectiveConnectTimeoutMs = Math.max(100, connectTimeoutMs);
        int effectiveRequestTimeoutMs = Math.max(100, requestTimeoutMs);
        int effectiveReadTimeoutMs = Math.max(100, readTimeoutMs);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(effectiveRequestTimeoutMs))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html, text/plain;q=0.9, text/markdown;q=0.9")
                    .GET()
                    .build();

            HttpClient client = clientForTimeout(effectiveConnectTimeoutMs);
            HttpResponse<byte[]> response = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
                    .get(effectiveReadTimeoutMs, TimeUnit.MILLISECONDS);

            int statusCode = response.statusCode();
            String contentType = response.headers()
                    .firstValue("content-type")
                    .orElse("");
            Long retryAfterMs = parseRetryAfterMs(
                    response.headers().firstValue("retry-after").orElse(null)
            );

            byte[] bytes = response.body() == null ? new byte[0] : response.body();
            long responseBytes = bytes.length;
            String originalBytesSha = bytes.length == 0 ? "" : sha256(bytes);

            if (statusCode < 200 || statusCode >= 300) {
                return FetchResult.unsuccessful(
                        statusCode,
                        contentType,
                        retryAfterMs,
                        FetchFailureType.HTTP_STATUS,
                        elapsedMs(startedAt),
                        responseBytes,
                        originalBytesSha,
                        "",
                        "",
                        false
                );
            }

            if (isAcceptedContent(url, contentType)) {
                Charset selectedCharset = selectCharset(url, contentType);
                String detectedCharset = selectedCharset.name();
                String decoded = new String(bytes, selectedCharset);
                boolean decodeFallbackUsed = false;

                if (looksLikeMojibake(decoded)) {
                    String utf8Decoded = new String(bytes, StandardCharsets.UTF_8);
                    if (!looksLikeMojibake(utf8Decoded)) {
                        decoded = utf8Decoded;
                        detectedCharset = StandardCharsets.UTF_8.name();
                        decodeFallbackUsed = true;
                    }
                }

                return FetchResult.success(
                        statusCode,
                        decoded,
                        contentType,
                        retryAfterMs,
                        elapsedMs(startedAt),
                        responseBytes,
                        originalBytesSha,
                        sha256(decoded),
                        detectedCharset,
                        decodeFallbackUsed
                );
            }

            return FetchResult.unsuccessful(
                    statusCode,
                    contentType,
                    retryAfterMs,
                    FetchFailureType.UNSUPPORTED_CONTENT,
                    elapsedMs(startedAt),
                    responseBytes,
                    originalBytesSha,
                    "",
                    "",
                    false
            );
        } catch (TimeoutException ignored) {
            return FetchResult.unsuccessful(
                    0,
                    "",
                    null,
                    FetchFailureType.TIMEOUT,
                    elapsedMs(startedAt),
                    0L,
                    "",
                    "",
                    "",
                    false
            );
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return FetchResult.unsuccessful(
                    0,
                    "",
                    null,
                    FetchFailureType.INTERRUPTED,
                    elapsedMs(startedAt),
                    0L,
                    "",
                    "",
                    "",
                    false
            );
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof HttpTimeoutException || cause instanceof HttpConnectTimeoutException) {
                return FetchResult.unsuccessful(
                        0,
                        "",
                        null,
                        FetchFailureType.TIMEOUT,
                        elapsedMs(startedAt),
                        0L,
                        "",
                        "",
                        "",
                        false
                );
            }
            if (cause instanceof IllegalArgumentException) {
                return FetchResult.unsuccessful(
                        0,
                        "",
                        null,
                        FetchFailureType.INVALID_REQUEST,
                        elapsedMs(startedAt),
                        0L,
                        "",
                        "",
                        "",
                        false
                );
            }
            return FetchResult.unsuccessful(
                    0,
                    "",
                    null,
                    FetchFailureType.NETWORK,
                    elapsedMs(startedAt),
                    0L,
                    "",
                    "",
                    "",
                    false
            );
        } catch (IllegalArgumentException ignored) {
            return FetchResult.unsuccessful(
                    0,
                    "",
                    null,
                    FetchFailureType.INVALID_REQUEST,
                    elapsedMs(startedAt),
                    0L,
                    "",
                    "",
                    "",
                    false
            );
        } catch (Exception ignored) {
            return FetchResult.unsuccessful(
                    0,
                    "",
                    null,
                    FetchFailureType.NETWORK,
                    elapsedMs(startedAt),
                    0L,
                    "",
                    "",
                    "",
                    false
            );
        }
    }

    private HttpClient clientForTimeout(int connectTimeoutMs) {
        return clientsByConnectTimeoutMs.computeIfAbsent(connectTimeoutMs, value -> HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofMillis(value))
                .build());
    }

    private static boolean isAcceptedContent(String url, String contentType) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        String lowUrl = url == null ? "" : url.toLowerCase(Locale.ROOT);

        if (ct.isBlank()) {
            return true;
        }
        if (ct.contains("text/html") || ct.contains("text/plain") || ct.contains("text/markdown")) {
            return true;
        }
        return lowUrl.contains("raw.githubusercontent.com") || lowUrl.endsWith(".md");
    }

    private static Charset selectCharset(String url, String contentType) {
        if (hostEquals(url, "raw.githubusercontent.com")) {
            return StandardCharsets.UTF_8;
        }
        if (isMarkdownPath(url) && isTextLike(contentType)) {
            return StandardCharsets.UTF_8;
        }
        return resolveCharset(contentType).orElse(StandardCharsets.UTF_8);
    }

    private static boolean hostEquals(String url, String host) {
        try {
            URI uri = URI.create(url);
            String parsedHost = uri.getHost();
            return parsedHost != null && parsedHost.equalsIgnoreCase(host);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isMarkdownPath(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            return path != null && path.toLowerCase(Locale.ROOT).endsWith(".md");
        } catch (Exception e) {
            return url != null && url.toLowerCase(Locale.ROOT).endsWith(".md");
        }
    }

    private static boolean isTextLike(String contentType) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        return ct.isBlank()
                || ct.startsWith("text/plain")
                || ct.startsWith("text/markdown")
                || ct.startsWith("text/x-markdown");
    }

    private static Optional<Charset> resolveCharset(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = CHARSET_PATTERN.matcher(contentType);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String name = matcher.group(1).trim();
        try {
            return Optional.of(Charset.forName(name));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private static boolean looksLikeMojibake(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.contains("â€œ")
                || text.contains("â€")
                || text.contains("Ã")
                || text.contains("ÔÇ");
    }

    private static Long parseRetryAfterMs(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        String trimmed = headerValue.trim();
        try {
            long seconds = Long.parseLong(trimmed);
            return Math.max(0L, seconds * 1000L);
        } catch (NumberFormatException ignored) {
        }
        try {
            ZonedDateTime retryAt = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME);
            long millis = Duration.between(ZonedDateTime.now(retryAt.getZone()), retryAt).toMillis();
            return Math.max(0L, millis);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static long elapsedMs(long startedAtNanos) {
        return Duration.ofNanos(System.nanoTime() - startedAtNanos).toMillis();
    }

    private static String sha256(byte[] value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public record FetchResult(
            boolean success,
            int statusCode,
            String body,
            String contentType,
            Long retryAfterMs,
            FetchFailureType failureType,
            long latencyMs,
            long responseBytes,
            String originalBytesSha256,
            String decodedTextSha256,
            String detectedCharset,
            boolean decodeFallbackUsed
    ) {
        public static FetchResult success(
                int statusCode,
                String body,
                String contentType,
                Long retryAfterMs,
                long latencyMs,
                long responseBytes,
                String originalBytesSha256,
                String decodedTextSha256,
                String detectedCharset,
                boolean decodeFallbackUsed
        ) {
            return new FetchResult(
                    true,
                    statusCode,
                    body,
                    contentType,
                    retryAfterMs,
                    FetchFailureType.NONE,
                    latencyMs,
                    responseBytes,
                    originalBytesSha256,
                    decodedTextSha256,
                    detectedCharset,
                    decodeFallbackUsed
            );
        }

        public static FetchResult unsuccessful(
                int statusCode,
                String contentType,
                Long retryAfterMs,
                FetchFailureType failureType,
                long latencyMs,
                long responseBytes,
                String originalBytesSha256,
                String decodedTextSha256,
                String detectedCharset,
                boolean decodeFallbackUsed
        ) {
            return new FetchResult(
                    false,
                    statusCode,
                    "",
                    contentType,
                    retryAfterMs,
                    failureType,
                    latencyMs,
                    responseBytes,
                    originalBytesSha256,
                    decodedTextSha256,
                    detectedCharset,
                    decodeFallbackUsed
            );
        }
    }

    public enum FetchFailureType {
        NONE,
        HTTP_STATUS,
        TIMEOUT,
        NETWORK,
        INTERRUPTED,
        UNSUPPORTED_CONTENT,
        INVALID_REQUEST
    }

    public enum RetryClass {
        NONE,
        FAST,
        SLOW
    }

    public record RetryDecision(boolean retry, RetryClass retryClass, long delayMs) {
        public static RetryDecision noRetry() {
            return new RetryDecision(false, RetryClass.NONE, 0L);
        }
    }
}
