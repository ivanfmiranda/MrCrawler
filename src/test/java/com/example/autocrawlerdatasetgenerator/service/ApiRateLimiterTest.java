package com.example.autocrawlerdatasetgenerator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiRateLimiterTest {

    @Test
    void shouldAllowRequestsWithinBurstCapacity() {
        ApiRateLimiter limiter = new ApiRateLimiter();
        String key = "key-1|127.0.0.1";

        assertTrue(limiter.allowAt(key, 60, 3, 0));
        assertTrue(limiter.allowAt(key, 60, 3, 0));
        assertTrue(limiter.allowAt(key, 60, 3, 0));
        assertFalse(limiter.allowAt(key, 60, 3, 0));
    }

    @Test
    void shouldRefillTokensOverTime() {
        ApiRateLimiter limiter = new ApiRateLimiter();
        String key = "key-2|127.0.0.1";

        assertTrue(limiter.allowAt(key, 1, 2, 0));
        assertTrue(limiter.allowAt(key, 1, 2, 0));
        assertFalse(limiter.allowAt(key, 1, 2, 0));

        assertTrue(limiter.allowAt(key, 1, 2, 60_000));
        assertFalse(limiter.allowAt(key, 1, 2, 60_000));
    }
}
