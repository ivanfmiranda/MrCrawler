package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlResult;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import com.example.autocrawlerdatasetgenerator.model.LiveRunProgress;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class AdminCrawlRunnerService {
    private static final Logger log = LoggerFactory.getLogger(AdminCrawlRunnerService.class);
    private final CrawlService crawlService;
    private final CrawlMetadataService crawlMetadataService;
    private final AdminRunTelemetryService adminRunTelemetryService;
    private final ThreadPoolExecutor executor;
    private final int queueCapacity;

    public AdminCrawlRunnerService(
            CrawlService crawlService,
            CrawlMetadataService crawlMetadataService,
            AdminRunTelemetryService adminRunTelemetryService,
            @Value("${crawler.admin-runner.max-workers:2}") int maxWorkers,
            @Value("${crawler.admin-runner.queue-capacity:32}") int queueCapacity
    ) {
        this.crawlService = crawlService;
        this.crawlMetadataService = crawlMetadataService;
        this.adminRunTelemetryService = adminRunTelemetryService;
        int safeWorkers = Math.max(1, maxWorkers);
        this.queueCapacity = Math.max(1, queueCapacity);
        AtomicInteger threadSequence = new AtomicInteger(0);
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable);
            thread.setName("crawl-admin-" + threadSequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.executor = new ThreadPoolExecutor(
                safeWorkers,
                safeWorkers,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(this.queueCapacity),
                threadFactory,
                new ThreadPoolExecutor.AbortPolicy()
        );
        this.executor.prestartAllCoreThreads();
    }

    public StartResult startAsync(CrawlRequest request) {
        String launchId = UUID.randomUUID().toString();

        log.info(
                "[crawl-dispatch] launchId={} dataset={} mode={} seeds={} terms={}",
                launchId,
                safe(request == null ? null : request.getDatasetName()),
                request == null || request.getCrawlMode() == null ? "DISCOVER" : request.getCrawlMode().name(),
                request == null || request.getSeeds() == null ? 0 : request.getSeeds().size(),
                request == null || request.getTerms() == null ? 0 : request.getTerms().size()
        );

        CrawlRunContext queuedRunContext;
        try {
            queuedRunContext = crawlMetadataService.queueRun(request);
        } catch (Exception e) {
            log.error(
                    "[crawl-dispatch-failed] launchId={} dataset={} error={}",
                    launchId,
                    safe(request == null ? null : request.getDatasetName()),
                    safe(e.getMessage()),
                    e
            );
            return new StartResult(launchId, "", "Falha ao agendar crawl.");
        }

        AtomicReference<String> runIdRef = new AtomicReference<>(safe(queuedRunContext == null ? null : queuedRunContext.runId()));
        if (!safe(runIdRef.get()).isBlank()) {
            adminRunTelemetryService.onQueued(queuedRunContext, request);
            log.info(
                    "[crawl-queued] launchId={} runId={} dataset={} version={}",
                    launchId,
                    safe(queuedRunContext.runId()),
                    safe(queuedRunContext.datasetName()),
                    queuedRunContext.datasetVersion()
            );
        }

        Runnable workerTask = () -> {
            log.info(
                    "[crawl-worker-picked] launchId={} runId={} dataset={} version={}",
                    launchId,
                    safe(queuedRunContext == null ? null : queuedRunContext.runId()),
                    safe(queuedRunContext == null ? null : queuedRunContext.datasetName()),
                    queuedRunContext == null ? 0 : queuedRunContext.datasetVersion()
            );
            try {
                log.info(
                        "[crawl-worker-starting] launchId={} runId={} dataset={} version={}",
                        launchId,
                        safe(queuedRunContext == null ? null : queuedRunContext.runId()),
                        safe(queuedRunContext == null ? null : queuedRunContext.datasetName()),
                        queuedRunContext == null ? 0 : queuedRunContext.datasetVersion()
                );
                CrawlResult result = crawlService.run(request, queuedRunContext, new CrawlService.RunObserver() {
                    @Override
                    public void onStarted(CrawlRunContext runContext, CrawlRequest req) {
                        if (runContext != null && runContext.runId() != null && !runContext.runId().isBlank()) {
                            runIdRef.set(runContext.runId());
                            MDC.put("runId", runContext.runId());
                            log.info(
                                    "[crawl-worker-started] launchId={} runId={} dataset={} version={}",
                                    launchId,
                                    runContext.runId(),
                                    safe(runContext.datasetName()),
                                    runContext.datasetVersion()
                            );
                        }
                    }

                    @Override
                    public void onFinished(
                            CrawlRunContext runContext,
                            String terminalStatus,
                            String error,
                            Map<String, Long> stats,
                            int queueDepth,
                            int uniqueVisited
                    ) {
                        String runId = runContext == null ? "" : safe(runContext.runId());
                        if (!runId.isBlank()) {
                            MDC.put("runId", runId);
                        }
                        log.info(
                                "[crawl-worker-finished] launchId={} runId={} status={} error={}",
                                launchId,
                                runId,
                                safe(terminalStatus),
                                safe(error)
                        );
                    }
                });
                if (result == null || !result.ok()) {
                    String error = result == null ? "Crawl returned null result." : safe(result.error());
                    forceFinishAsFailedIfStillQueued(
                            queuedRunContext,
                            error,
                            result == null ? Map.of() : safeStats(result.stats())
                    );
                    log.error(
                            "[crawl-worker-result-error] launchId={} runId={} error={}",
                            launchId,
                            safe(runIdRef.get()),
                            error
                    );
                } else {
                    log.info(
                            "[crawl-worker-dispatched] launchId={} runId={} status=OK pagesFetched={} chunksWritten={}",
                            launchId,
                            safe(result.runId()),
                            Math.max(0, result.pagesFetched()),
                            Math.max(0, result.chunksWritten())
                    );
                }
            } catch (Throwable e) {
                String runId = safe(runIdRef.get());
                if (!runId.isBlank()) {
                    MDC.put("runId", runId);
                }
                forceFinishAsFailedIfStillQueued(queuedRunContext, safe(e.getMessage()), Map.of());
                log.error(
                        "[crawl-worker-error] launchId={} runId={} error={}",
                        launchId,
                        runId,
                        safe(e.getMessage()),
                        e
                );
            } finally {
                MDC.clear();
            }
        };

        try {
            executor.submit(workerTask);
        } catch (RejectedExecutionException rejected) {
            long activeWorkers = executor.getActiveCount();
            long queuedTasks = executor.getQueue().size();
            String queueError = "Admin crawl queue limit reached.";
            forceFinishAsFailedIfStillQueued(
                    queuedRunContext,
                    queueError,
                    Map.of(
                            "adminRunnerQueueRejected", 1L,
                            "adminRunnerActiveWorkers", activeWorkers,
                            "adminRunnerQueuedTasks", queuedTasks,
                            "adminRunnerQueueCapacity", (long) queueCapacity
                    )
            );
            crawlMetadataService.failRun(
                    queuedRunContext,
                    0,
                    0,
                    request == null ? "" : safe(request.getOutputPath()),
                    queueError,
                    Map.of(
                            "adminRunnerQueueRejected", 1L,
                            "adminRunnerActiveWorkers", activeWorkers,
                            "adminRunnerQueuedTasks", queuedTasks,
                            "adminRunnerQueueCapacity", (long) queueCapacity
                    )
            );
            log.warn(
                    "[crawl-worker-rejected] launchId={} runId={} activeWorkers={} queuedTasks={} queueCapacity={}",
                    launchId,
                    safe(runIdRef.get()),
                    activeWorkers,
                    queuedTasks,
                    queueCapacity
            );
            return new StartResult(launchId, safe(runIdRef.get()), "Fila de execucao cheia. Tente novamente em instantes.");
        } catch (Exception submitError) {
            log.error(
                    "[crawl-worker-submit-failed] launchId={} runId={} error={}",
                    launchId,
                    safe(runIdRef.get()),
                    safe(submitError.getMessage()),
                    submitError
            );
            String submitErrorMessage = safe(submitError.getMessage());
            forceFinishAsFailedIfStillQueued(queuedRunContext, submitErrorMessage, Map.of());
            crawlMetadataService.failRun(
                    queuedRunContext,
                    0,
                    0,
                    request == null ? "" : safe(request.getOutputPath()),
                    submitErrorMessage,
                    Map.of()
            );
            return new StartResult(launchId, safe(runIdRef.get()), "Falha ao agendar worker de crawl.");
        }

        String runId = safe(runIdRef.get());
        String message = runId.isBlank()
                ? "Crawl submitted. Run id will appear in runs list."
                : "Crawl queued.";
        return new StartResult(launchId, runId, message);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static Map<String, Long> safeStats(Map<String, Long> stats) {
        return stats == null ? Map.of() : stats;
    }

    private void forceFinishAsFailedIfStillQueued(
            CrawlRunContext runContext,
            String error,
            Map<String, Long> stats
    ) {
        if (runContext == null || runContext.runId() == null || runContext.runId().isBlank()) {
            return;
        }
        Optional<LiveRunProgress> liveOpt = adminRunTelemetryService.progress(runContext.runId());
        if (liveOpt.isPresent() && !"QUEUED".equalsIgnoreCase(safe(liveOpt.get().status()))) {
            return;
        }
        adminRunTelemetryService.onFinished(
                runContext,
                "FAILED",
                safe(error),
                safeStats(stats),
                0,
                0
        );
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public record StartResult(
            String launchId,
            String runId,
            String message
    ) {
    }
}
