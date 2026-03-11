package com.example.autocrawlerdatasetgenerator.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class ApiConcurrencyLimiter {
    private final Map<String, AtomicInteger> inFlightByKey = new ConcurrentHashMap<>();

    public boolean tryAcquire(String key, int limit) {
        if (key == null || key.isBlank()) {
            return false;
        }
        int normalizedLimit = Math.max(1, limit);
        AtomicInteger counter = inFlightByKey.computeIfAbsent(key, ignored -> new AtomicInteger(0));
        while (true) {
            int current = counter.get();
            if (current >= normalizedLimit) {
                return false;
            }
            if (counter.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    public void release(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        AtomicInteger counter = inFlightByKey.get(key);
        if (counter == null) {
            return;
        }
        int remaining = counter.decrementAndGet();
        if (remaining <= 0) {
            inFlightByKey.remove(key, counter);
        }
    }
}
