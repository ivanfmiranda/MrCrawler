package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.core.PolitenessManager;
import com.example.autocrawlerdatasetgenerator.core.ScopePolicy;
import com.example.autocrawlerdatasetgenerator.core.UrlFrontier;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

@Service
public class FrontierSnapshotService {
    private final boolean enabledByDefault;
    private final ObjectMapper mapper = new ObjectMapper();

    public FrontierSnapshotService(
            @Value("${crawler.frontier-snapshot.enabled:true}") boolean enabledByDefault
    ) {
        this.enabledByDefault = enabledByDefault;
    }

    public Optional<SnapshotState> load(CrawlRequest request) {
        if (!isEnabled(request) || !request.isResumeCrawl()) {
            return Optional.empty();
        }
        Path path = resolveSnapshotPath(request);
        if (!Files.exists(path)) {
            return Optional.empty();
        }

        try (GZIPInputStream gzip = new GZIPInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            SnapshotState state = mapper.readValue(gzip, SnapshotState.class);
            return Optional.ofNullable(state);
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public void save(
            CrawlRequest request,
            CrawlRunContext runContext,
            UrlFrontier frontier,
            ScopePolicy scopePolicy,
            PolitenessManager politenessManager
    ) {
        saveInternal(request, runContext, frontier, scopePolicy, politenessManager, false);
    }

    public void saveForced(
            CrawlRequest request,
            CrawlRunContext runContext,
            UrlFrontier frontier,
            ScopePolicy scopePolicy,
            PolitenessManager politenessManager
    ) {
        saveInternal(request, runContext, frontier, scopePolicy, politenessManager, true);
    }

    private void saveInternal(
            CrawlRequest request,
            CrawlRunContext runContext,
            UrlFrontier frontier,
            ScopePolicy scopePolicy,
            PolitenessManager politenessManager,
            boolean force
    ) {
        if (!force && !isEnabled(request)) {
            return;
        }
        Path path = resolveSnapshotPath(request);
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            SnapshotState state = new SnapshotState(
                    runContext == null ? "" : runContext.runId(),
                    runContext == null ? "" : runContext.datasetName(),
                    runContext == null ? 0 : runContext.datasetVersion(),
                    Instant.now().toString(),
                    request != null && request.getSeeds() != null
                            ? new ArrayList<>(request.getSeeds())
                            : List.of(),
                    frontier.snapshot(),
                    scopePolicy.snapshotBucketCounts(),
                    politenessManager.snapshotState()
            );

            try (GZIPOutputStream gzip = new GZIPOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))) {
                mapper.writeValue(gzip, state);
            }
        } catch (Exception ignored) {
        }
    }

    public void restore(
            SnapshotState state,
            UrlFrontier frontier,
            ScopePolicy scopePolicy,
            PolitenessManager politenessManager
    ) {
        if (state == null) {
            return;
        }
        if (state.frontierSnapshot() != null) {
            frontier.restore(state.frontierSnapshot());
        }
        if (state.bucketCounts() != null) {
            scopePolicy.restoreBucketCounts(state.bucketCounts());
        }
        if (state.politenessState() != null) {
            politenessManager.restoreState(state.politenessState());
        }
    }

    public void delete(CrawlRequest request) {
        if (!isEnabled(request)) {
            return;
        }
        Path path = resolveSnapshotPath(request);
        try {
            Files.deleteIfExists(path);
        } catch (Exception ignored) {
        }
    }

    private boolean isEnabled(CrawlRequest request) {
        if (!enabledByDefault) {
            return false;
        }
        return request == null || request.isFrontierSnapshotEnabled();
    }

    private Path resolveSnapshotPath(CrawlRequest request) {
        if (request != null && request.getFrontierSnapshotPath() != null && !request.getFrontierSnapshotPath().isBlank()) {
            return Paths.get(request.getFrontierSnapshotPath().trim());
        }
        String stateDir = request == null || request.getStateDir() == null || request.getStateDir().isBlank()
                ? ".crawler-state"
                : request.getStateDir();
        return Paths.get(stateDir, "frontier-state.json.gz");
    }

    public record SnapshotState(
            String runId,
            String datasetName,
            int datasetVersion,
            String savedAt,
            List<String> seedUrls,
            UrlFrontier.FrontierSnapshot frontierSnapshot,
            Map<String, Integer> bucketCounts,
            PolitenessManager.State politenessState
    ) {
    }
}
