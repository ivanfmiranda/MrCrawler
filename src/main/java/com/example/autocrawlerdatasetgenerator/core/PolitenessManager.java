package com.example.autocrawlerdatasetgenerator.core;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class PolitenessManager {
    private final int delayMs;
    private final int maxBackoffMs;
    private final Map<String, Long> nextAllowedAtByHost = new ConcurrentHashMap<>();
    private final Map<String, Integer> throttledAttemptsByHost = new ConcurrentHashMap<>();
    private final Map<String, Integer> delayOverrideByHost = new ConcurrentHashMap<>();

    public PolitenessManager(int delayMs, int maxBackoffMs) {
        this.delayMs = Math.max(0, delayMs);
        this.maxBackoffMs = Math.max(this.delayMs, maxBackoffMs);
    }

    public void awaitTurn(String url) {
        String host = hostOf(url);
        if (host.isBlank()) {
            return;
        }

        long now = System.currentTimeMillis();
        long allowedAt = nextAllowedAtByHost.getOrDefault(host, 0L);
        long waitMs = allowedAt - now;
        if (waitMs <= 0) {
            return;
        }
        try {
            Thread.sleep(waitMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void setHostDelayOverride(String url, Integer delayMs) {
        if (delayMs == null || delayMs < 0) {
            return;
        }
        String host = hostOf(url);
        if (host.isBlank()) {
            return;
        }
        delayOverrideByHost.put(host, delayMs);
    }

    public void onResponse(String url, int statusCode, Long retryAfterMs) {
        String host = hostOf(url);
        if (host.isBlank()) {
            return;
        }

        long hostDelayMs = effectiveDelayMs(host);
        long now = System.currentTimeMillis();
        long nextAt = now + hostDelayMs;

        if (isThrottleStatus(statusCode)) {
            int attempt = throttledAttemptsByHost.merge(host, 1, Integer::sum);
            long computedBackoff = exponentialBackoffMs(attempt, hostDelayMs);
            long headerBackoff = retryAfterMs == null
                    ? 0L
                    : clamp(retryAfterMs, hostDelayMs, Math.max(hostDelayMs, maxBackoffMs));
            long backoff = Math.max(computedBackoff, headerBackoff);
            nextAt = Math.max(nextAt, now + backoff);
        } else if (statusCode > 0 && statusCode < 400) {
            throttledAttemptsByHost.remove(host);
        }

        nextAllowedAtByHost.merge(host, nextAt, Math::max);
    }

    public State snapshotState() {
        return new State(
                Map.copyOf(nextAllowedAtByHost),
                Map.copyOf(throttledAttemptsByHost),
                Map.copyOf(delayOverrideByHost)
        );
    }

    public void restoreState(State state) {
        if (state == null) {
            return;
        }

        nextAllowedAtByHost.clear();
        throttledAttemptsByHost.clear();
        delayOverrideByHost.clear();

        if (state.nextAllowedAtByHost() != null) {
            nextAllowedAtByHost.putAll(state.nextAllowedAtByHost());
        }
        if (state.throttledAttemptsByHost() != null) {
            throttledAttemptsByHost.putAll(state.throttledAttemptsByHost());
        }
        if (state.delayOverrideByHost() != null) {
            delayOverrideByHost.putAll(state.delayOverrideByHost());
        }
    }

    private long effectiveDelayMs(String host) {
        Integer override = delayOverrideByHost.get(host);
        if (override == null) {
            return delayMs;
        }
        return Math.max(0, override);
    }

    private long exponentialBackoffMs(int attempt, long baseDelayMs) {
        long base = Math.max(baseDelayMs, 500);
        int boundedAttempt = Math.min(attempt, 8);
        long multiplier = 1L << boundedAttempt;
        long backoff = base * multiplier;
        return clamp(backoff, baseDelayMs, Math.max(baseDelayMs, maxBackoffMs));
    }

    private static boolean isThrottleStatus(int statusCode) {
        return statusCode == 429 || statusCode == 403 || statusCode == 503;
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String hostOf(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    public record State(
            Map<String, Long> nextAllowedAtByHost,
            Map<String, Integer> throttledAttemptsByHost,
            Map<String, Integer> delayOverrideByHost
    ) {
    }
}
