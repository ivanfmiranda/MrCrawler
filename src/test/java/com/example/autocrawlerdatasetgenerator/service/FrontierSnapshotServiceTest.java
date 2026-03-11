package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.core.PolitenessManager;
import com.example.autocrawlerdatasetgenerator.core.ScopePolicy;
import com.example.autocrawlerdatasetgenerator.core.UrlCanonicalizer;
import com.example.autocrawlerdatasetgenerator.core.UrlFrontier;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontierSnapshotServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void saveLoadRestoreAndDeleteShouldWork() {
        FrontierSnapshotService service = new FrontierSnapshotService(true);
        Path snapshotPath = tempDir.resolve("frontier-state.json.gz");

        CrawlRequest request = new CrawlRequest();
        request.setResumeCrawl(true);
        request.setFrontierSnapshotEnabled(true);
        request.setFrontierSnapshotPath(snapshotPath.toString());
        request.setStateDir(tempDir.toString());
        request.setSeeds(List.of("https://example.com/"));

        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(List.of(), true);
        ScopePolicy scope = new ScopePolicy(List.of(), List.of(), List.of(), List.of(), Map.of("/news", 2));
        UrlFrontier frontier = new UrlFrontier(3, canonicalizer, scope);
        frontier.addSeedUrls(List.of("https://example.com/", "https://example.com/news"));
        frontier.pushLinks(0, Set.of("https://example.com/news/a"));
        scope.tryAcquireBucket("https://example.com/news/a");

        PolitenessManager politeness = new PolitenessManager(100, 1000);
        politeness.setHostDelayOverride("https://example.com/news/a", 900);
        politeness.onResponse("https://example.com/news/a", 429, 500L);

        CrawlRunContext runContext = new CrawlRunContext("run-1", "dataset", 3, true);
        service.save(request, runContext, frontier, scope, politeness);
        assertTrue(Files.exists(snapshotPath));

        Optional<FrontierSnapshotService.SnapshotState> loaded = service.load(request);
        assertTrue(loaded.isPresent());

        ScopePolicy restoredScope = new ScopePolicy(List.of(), List.of(), List.of(), List.of(), Map.of("/news", 2));
        UrlFrontier restoredFrontier = new UrlFrontier(3, canonicalizer, restoredScope);
        PolitenessManager restoredPoliteness = new PolitenessManager(100, 1000);
        service.restore(loaded.orElseThrow(), restoredFrontier, restoredScope, restoredPoliteness);

        assertEquals(frontier.size(), restoredFrontier.size());
        assertEquals(scope.snapshotBucketCounts(), restoredScope.snapshotBucketCounts());
        assertEquals(
                politeness.snapshotState().throttledAttemptsByHost(),
                restoredPoliteness.snapshotState().throttledAttemptsByHost()
        );

        service.delete(request);
        assertFalse(Files.exists(snapshotPath));
    }
}
