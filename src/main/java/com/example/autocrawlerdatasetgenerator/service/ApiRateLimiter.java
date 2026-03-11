package com.example.autocrawlerdatasetgenerator.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ApiRateLimiter {
    private final Map<String, BucketState> buckets = new ConcurrentHashMap<>();

    public boolean allow(String key, int requestsPerMinute, int burstCapacity) {
        return allowAt(key, requestsPerMinute, burstCapacity, System.currentTimeMillis());
    }

    boolean allowAt(String key, int requestsPerMinute, int burstCapacity, long nowMillis) {
        if (key == null || key.isBlank()) {
            return false;
        }
        int rpm = Math.max(1, requestsPerMinute);
        int burst = Math.max(1, burstCapacity);
        BucketState state = buckets.computeIfAbsent(key, ignored -> new BucketState(burst, nowMillis));
        synchronized (state) {
            double elapsedMinutes = Math.max(0d, (nowMillis - state.lastRefillMillis) / 60_000d);
            state.tokens = Math.min(burst, state.tokens + (elapsedMinutes * rpm));
            state.lastRefillMillis = nowMillis;
            if (state.tokens < 1d) {
                return false;
            }
            state.tokens -= 1d;
            return true;
        }
    }

    private static class BucketState {
        private double tokens;
        private long lastRefillMillis;

        private BucketState(double tokens, long lastRefillMillis) {
            this.tokens = tokens;
            this.lastRefillMillis = lastRefillMillis;
        }
    }
}
