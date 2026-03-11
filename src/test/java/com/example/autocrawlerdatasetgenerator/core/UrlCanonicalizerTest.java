package com.example.autocrawlerdatasetgenerator.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UrlCanonicalizerTest {

    @Test
    void canonicalizeShouldNormalizeAndKeepAllowedQueryParameters() {
        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(List.of("lang", "id"), true);

        UrlCanonicalizer.CanonicalizationResult result = canonicalizer.canonicalizeDetailed(
                "HTTPS://Example.com/docs//guide/?utm_source=test&lang=pt&id=42#top"
        );

        assertTrue(result.accepted());
        assertEquals("https://example.com/docs/guide?id=42&lang=pt", result.canonicalUrl());
    }

    @Test
    void canonicalizeShouldRejectBlockedAsset() {
        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(List.of(), true);

        UrlCanonicalizer.CanonicalizationResult result = canonicalizer.canonicalizeDetailed(
                "https://example.com/static/app.js"
        );

        assertEquals(UrlCanonicalizer.Reason.BLOCKED_ASSET, result.reason());
    }

    @Test
    void canonicalizeShouldRejectPaginationQueryTrapEvenWhenDroppingAllQueryParams() {
        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(List.of(), true);

        UrlCanonicalizer.CanonicalizationResult result = canonicalizer.canonicalizeDetailed(
                "https://example.com/news?page=2"
        );

        assertEquals(UrlCanonicalizer.Reason.PAGINATION_TRAP, result.reason());
    }

    @Test
    void canonicalizeShouldAcceptFirstPaginationPage() {
        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(List.of(), true);

        UrlCanonicalizer.CanonicalizationResult result = canonicalizer.canonicalizeDetailed(
                "https://example.com/news?page=1&utm_source=x"
        );

        assertTrue(result.accepted());
        assertEquals("https://example.com/news", result.canonicalUrl());
    }
}
