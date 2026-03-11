package com.example.autocrawlerdatasetgenerator.core;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScopePolicyTest {

    @Test
    void isAllowedShouldApplyDefaultAndCustomBlocks() {
        ScopePolicy policy = new ScopePolicy(
                List.of(),
                List.of("/forbidden"),
                List.of(),
                List.of(),
                Map.of()
        );

        assertFalse(policy.isAllowed("https://example.com/login"));
        assertFalse(policy.isAllowed("https://example.com/tag/celulares"));
        assertFalse(policy.isAllowed("https://example.com/reviews/page/2"));
        assertFalse(policy.isAllowed("https://example.com/docs/forbidden/extra"));
        assertTrue(policy.isAllowed("https://example.com/review/iphone-16"));
    }

    @Test
    void tryAcquireBucketShouldRespectLimit() {
        ScopePolicy policy = new ScopePolicy(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Map.of("/review", 2)
        );

        assertTrue(policy.tryAcquireBucket("https://example.com/review/a"));
        assertTrue(policy.tryAcquireBucket("https://example.com/review/b"));
        assertFalse(policy.tryAcquireBucket("https://example.com/review/c"));
    }

    @Test
    void snapshotAndRestoreShouldKeepBucketCounters() {
        ScopePolicy original = new ScopePolicy(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Map.of("/news", 2)
        );
        assertTrue(original.tryAcquireBucket("https://example.com/news/a"));

        ScopePolicy restored = new ScopePolicy(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Map.of("/news", 2)
        );
        restored.restoreBucketCounts(original.snapshotBucketCounts());

        assertTrue(restored.tryAcquireBucket("https://example.com/news/b"));
        assertFalse(restored.tryAcquireBucket("https://example.com/news/c"));
    }
}
