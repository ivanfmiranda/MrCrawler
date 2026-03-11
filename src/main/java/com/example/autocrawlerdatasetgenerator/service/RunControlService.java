package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.RunControlActionResult;
import com.example.autocrawlerdatasetgenerator.model.RunControlStatusResult;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class RunControlService {
    private final RunControlRegistry runControlRegistry;
    private final CrawlMetadataService crawlMetadataService;
    private final CrawlService crawlService;
    private final ExecutorService resumeExecutor = Executors.newCachedThreadPool();

    public RunControlService(
            RunControlRegistry runControlRegistry,
            CrawlMetadataService crawlMetadataService,
            CrawlService crawlService
    ) {
        this.runControlRegistry = runControlRegistry;
        this.crawlMetadataService = crawlMetadataService;
        this.crawlService = crawlService;
    }

    public RunControlActionResult requestPause(String runId) {
        boolean activeRun = runControlRegistry.requestPause(runId);
        boolean metadataUpdated = crawlMetadataService.markPauseRequested(runId);
        boolean accepted = activeRun || metadataUpdated;
        String message = accepted
                ? "Pause requested. Run will snapshot and stop safely."
                : "Run not found or not active.";
        return new RunControlActionResult(runId, "PAUSE", accepted, activeRun, metadataUpdated, message);
    }

    public RunControlActionResult requestCancel(String runId) {
        boolean activeRun = runControlRegistry.requestCancel(runId);
        boolean metadataUpdated = crawlMetadataService.markCancelRequested(runId);
        boolean accepted = activeRun || metadataUpdated;
        String message = accepted
                ? "Cancel requested. Run will stop on next control check."
                : "Run not found or not active.";
        return new RunControlActionResult(runId, "CANCEL", accepted, activeRun, metadataUpdated, message);
    }

    public RunControlActionResult resume(String runId) {
        Optional<CrawlRequest> requestOpt = crawlMetadataService.loadRequestForRun(runId);
        if (requestOpt.isEmpty()) {
            return new RunControlActionResult(
                    runId,
                    "RESUME",
                    false,
                    false,
                    false,
                    "Run request metadata not found. Cannot resume."
            );
        }

        CrawlRequest request = requestOpt.get();
        request.setResumeCrawl(true);
        request.setFrontierSnapshotEnabled(true);
        resumeExecutor.submit(() -> crawlService.run(request));
        crawlMetadataService.appendRunEvent(
                runId,
                "INFO",
                "RUN_RESUME_REQUESTED",
                "Resume worker started in background.",
                java.util.Map.of("resumeCrawl", true)
        );
        return new RunControlActionResult(
                runId,
                "RESUME",
                true,
                false,
                true,
                "Resume worker started in background."
        );
    }

    public RunControlStatusResult status(String runId) {
        RunControlRegistry.ControlState controlState = runControlRegistry.state(runId);
        Optional<CrawlMetadataService.RunControlStatus> statusOpt = crawlMetadataService.getRunControlStatus(runId);

        CrawlMetadataService.RunControlStatus metadataStatus = statusOpt.orElse(null);
        Instant pauseRequestedAt = controlState.pauseRequestedAt();
        if (pauseRequestedAt == null && metadataStatus != null) {
            pauseRequestedAt = metadataStatus.pauseRequestedAt();
        }

        Instant cancelRequestedAt = controlState.cancelRequestedAt();
        if (cancelRequestedAt == null && metadataStatus != null) {
            cancelRequestedAt = metadataStatus.cancelRequestedAt();
        }

        String status = metadataStatus == null
                ? (controlState.running() ? "RUNNING" : "UNKNOWN")
                : metadataStatus.status();
        boolean pauseRequested = controlState.pauseRequested()
                || (metadataStatus != null && metadataStatus.pauseRequestedAt() != null);
        boolean cancelRequested = controlState.cancelRequested()
                || (metadataStatus != null && metadataStatus.cancelRequestedAt() != null);

        return new RunControlStatusResult(
                runId,
                controlState.running(),
                pauseRequested,
                cancelRequested,
                toIso(pauseRequestedAt),
                toIso(cancelRequestedAt),
                status,
                metadataStatus == null ? null : toIso(metadataStatus.startedAt()),
                metadataStatus == null ? null : toIso(metadataStatus.stoppedAt()),
                metadataStatus == null ? null : toIso(metadataStatus.finishedAt())
        );
    }

    @PreDestroy
    void shutdown() {
        resumeExecutor.shutdownNow();
    }

    private static String toIso(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
