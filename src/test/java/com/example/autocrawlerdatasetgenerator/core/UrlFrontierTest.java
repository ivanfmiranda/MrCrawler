package com.example.autocrawlerdatasetgenerator.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UrlFrontierTest {

    @Test
    void snapshotAndRestoreShouldKeepQueueBehaviorAndDedupe() {
        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(List.of(), true);
        ScopePolicy scope = new ScopePolicy(List.of(), List.of(), List.of(), List.of(), Map.of());
        UrlFrontier frontier = new UrlFrontier(3, canonicalizer, scope);

        assertEquals(2, frontier.addSeedUrls(List.of(
                "https://example.com/",
                "https://example.com/review/model-x"
        )).enqueued());

        UrlFrontier.EnqueueResult linkResult = frontier.pushLinks(0, Set.of(
                "https://example.com/news/1",
                "https://example.com/assets/app.js"
        ));
        assertEquals(1, linkResult.enqueued());
        assertEquals(1, linkResult.skippedAsset());

        UrlFrontier.FrontierSnapshot snapshot = frontier.snapshot();

        UrlFrontier restored = new UrlFrontier(
                3,
                canonicalizer,
                new ScopePolicy(List.of(), List.of(), List.of(), List.of(), Map.of())
        );
        restored.restore(snapshot);

        assertEquals(drain(frontier), drain(restored));
        assertEquals(0, restored.addSeedUrls(List.of("https://example.com/")).enqueued());
    }

    private static List<String> drain(UrlFrontier frontier) {
        List<String> out = new ArrayList<>();
        while (frontier.hasNext()) {
            UrlFrontier.QueueItem item = frontier.next();
            out.add(item.url());
        }
        return out;
    }
}
