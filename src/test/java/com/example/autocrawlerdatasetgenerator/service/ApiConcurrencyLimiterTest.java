package com.example.autocrawlerdatasetgenerator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiConcurrencyLimiterTest {

    @Test
    void shouldEnforceConcurrentLimitAndRelease() {
        ApiConcurrencyLimiter limiter = new ApiConcurrencyLimiter();
        String key = "k1";

        assertTrue(limiter.tryAcquire(key, 2));
        assertTrue(limiter.tryAcquire(key, 2));
        assertFalse(limiter.tryAcquire(key, 2));

        limiter.release(key);
        assertTrue(limiter.tryAcquire(key, 2));
    }
}
