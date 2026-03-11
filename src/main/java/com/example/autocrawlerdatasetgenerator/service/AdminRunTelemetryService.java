package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import com.example.autocrawlerdatasetgenerator.model.LiveRunProgress;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AdminRunTelemetryService {
    private final ConcurrentHashMap<String, MutableProgress> byRunId = new ConcurrentHashMap<>();

    public void onQueued(CrawlRunContext runContext, CrawlRequest request) {
        if (runContext == null || runContext.runId() == null || runContext.runId().isBlank()) {
            return;
        }
        MutableProgress progress = byRunId.computeIfAbsent(runContext.runId(), MutableProgress::new);
        progress.datasetName = runContext.datasetName();
        progress.datasetVersion = runContext.datasetVersion();
        progress.maxPages = request == null ? 0 : Math.max(0, request.getMaxPages());
        progress.status = "QUEUED";
        Instant now = Instant.now();
        progress.startedAt = now;
        progress.updatedAt = now;
        progress.finishedAt = null;
        progress.error = null;
    }

    public void onStarted(CrawlRunContext runContext, CrawlRequest request) {
        if (runContext == null || runContext.runId() == null || runContext.runId().isBlank()) {
            return;
        }
        MutableProgress progress = byRunId.computeIfAbsent(runContext.runId(), MutableProgress::new);
        progress.datasetName = runContext.datasetName();
        progress.datasetVersion = runContext.datasetVersion();
        progress.maxPages = request == null ? 0 : Math.max(0, request.getMaxPages());
        progress.status = "RUNNING";
        Instant now = Instant.now();
        progress.startedAt = now;
        progress.updatedAt = now;
        progress.finishedAt = null;
        progress.error = null;
    }

    public void onProgress(
            CrawlRunContext runContext,
            Map<String, Long> stats,
            int queueDepth,
            int uniqueVisited
    ) {
        if (runContext == null || runContext.runId() == null || runContext.runId().isBlank()) {
            return;
        }
        MutableProgress progress = byRunId.computeIfAbsent(runContext.runId(), MutableProgress::new);
        long fetchedOk = value(stats, "fetchedOk");
        long fetchedFail = value(stats, "fetchedFail");
        progress.fetchedOk = fetchedOk;
        progress.fetchedFail = fetchedFail;
        progress.fetched = fetchedOk + fetchedFail;
        progress.chunksWritten = value(stats, "chunksWritten");
        progress.queueDepth = Math.max(0, queueDepth);
        progress.uniqueVisited = Math.max(0, uniqueVisited);
        progress.updatedAt = Instant.now();
    }

    public void onFinished(
            CrawlRunContext runContext,
            String terminalStatus,
            String error,
            Map<String, Long> stats,
            int queueDepth,
            int uniqueVisited
    ) {
        if (runContext == null || runContext.runId() == null || runContext.runId().isBlank()) {
            return;
        }
        MutableProgress progress = byRunId.computeIfAbsent(runContext.runId(), MutableProgress::new);
        onProgress(runContext, stats, queueDepth, uniqueVisited);
        progress.status = normalizeStatus(terminalStatus);
        progress.error = error == null || error.isBlank() ? null : error.trim();
        progress.finishedAt = Instant.now();
        progress.updatedAt = progress.finishedAt;
    }

    public Optional<LiveRunProgress> progress(String runId) {
        if (runId == null || runId.isBlank()) {
            return Optional.empty();
        }
        MutableProgress progress = byRunId.get(runId.trim());
        return progress == null ? Optional.empty() : Optional.of(progress.toRecord());
    }

    public List<LiveRunProgress> latest(int limit) {
        int safeLimit = Math.max(1, Math.min(500, limit));
        return byRunId.values().stream()
                .map(MutableProgress::toRecord)
                .sorted(Comparator.comparing((LiveRunProgress v) -> parseInstant(v.startedAt()))
                        .reversed()
                        .thenComparing(LiveRunProgress::runId))
                .limit(safeLimit)
                .toList();
    }

    private static long value(Map<String, Long> stats, String key) {
        if (stats == null || key == null || key.isBlank()) {
            return 0L;
        }
        return Math.max(0L, stats.getOrDefault(key, 0L));
    }

    private static Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return Instant.EPOCH;
        }
        try {
            return Instant.parse(value);
        } catch (Exception e) {
            return Instant.EPOCH;
        }
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "UNKNOWN";
        }
        return status.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private static final class MutableProgress {
        private final String runId;
        private String datasetName = "";
        private int datasetVersion = 0;
        private String status = "RUNNING";
        private Instant startedAt = Instant.now();
        private Instant updatedAt = Instant.now();
        private Instant finishedAt = null;
        private long fetched = 0L;
        private long fetchedOk = 0L;
        private long fetchedFail = 0L;
        private long chunksWritten = 0L;
        private long queueDepth = 0L;
        private long uniqueVisited = 0L;
        private String error = null;
        private int maxPages = 0;

        private MutableProgress(String runId) {
            this.runId = runId;
        }

        private LiveRunProgress toRecord() {
            boolean terminal = isTerminalStatus(status);
            double pagesPerMinute = 0d;
            Long etaSeconds = null;
            Instant elapsedUntil = terminal && finishedAt != null ? finishedAt : Instant.now();
            long elapsedSeconds = Math.max(1L, java.time.Duration.between(startedAt, elapsedUntil).toSeconds());
            if (fetched > 0L) {
                pagesPerMinute = (fetched * 60d) / elapsedSeconds;
                if (terminal || queueDepth <= 0L && maxPages > 0 && fetched >= maxPages) {
                    etaSeconds = 0L;
                } else if (maxPages > 0 && pagesPerMinute > 0d && fetched < maxPages) {
                    long remaining = Math.max(0L, maxPages - fetched);
                    etaSeconds = Math.max(0L, Math.round((remaining / pagesPerMinute) * 60d));
                }
            } else if (terminal) {
                etaSeconds = 0L;
            }
            return new LiveRunProgress(
                    runId,
                    datasetName,
                    datasetVersion,
                    status,
                    startedAt == null ? null : startedAt.toString(),
                    updatedAt == null ? null : updatedAt.toString(),
                    finishedAt == null ? null : finishedAt.toString(),
                    fetched,
                    fetchedOk,
                    fetchedFail,
                    chunksWritten,
                    queueDepth,
                    uniqueVisited,
                    pagesPerMinute,
                    etaSeconds,
                    error,
                    maxPages
            );
        }

        private static boolean isTerminalStatus(String status) {
            if (status == null || status.isBlank()) {
                return false;
            }
            String normalized = status.trim().toUpperCase(java.util.Locale.ROOT);
            return "COMPLETED".equals(normalized)
                    || "FAILED".equals(normalized)
                    || "CANCELLED".equals(normalized)
                    || "PAUSED".equals(normalized)
                    || "STOPPED".equals(normalized);
        }
    }
}
