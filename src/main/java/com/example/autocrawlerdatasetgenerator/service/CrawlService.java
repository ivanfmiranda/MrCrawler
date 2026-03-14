package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.core.ContentHashStore;
import com.example.autocrawlerdatasetgenerator.core.CrawlStats;
import com.example.autocrawlerdatasetgenerator.core.ExtractedPage;
import com.example.autocrawlerdatasetgenerator.core.HtmlExtractor;
import com.example.autocrawlerdatasetgenerator.core.JsonlWriter;
import com.example.autocrawlerdatasetgenerator.core.PageFetcher;
import com.example.autocrawlerdatasetgenerator.core.PolitenessManager;
import com.example.autocrawlerdatasetgenerator.core.QualityEvaluator;
import com.example.autocrawlerdatasetgenerator.core.RobotsTxtManager;
import com.example.autocrawlerdatasetgenerator.core.ScopePolicy;
import com.example.autocrawlerdatasetgenerator.core.SitemapSeeder;
import com.example.autocrawlerdatasetgenerator.core.TextChunker;
import com.example.autocrawlerdatasetgenerator.core.UrlCanonicalizer;
import com.example.autocrawlerdatasetgenerator.core.UrlFrontier;
import com.example.autocrawlerdatasetgenerator.core.VisitedUrlStore;
import com.example.autocrawlerdatasetgenerator.model.CrawlPageRecord;
import com.example.autocrawlerdatasetgenerator.model.CrawlMode;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlResult;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.dataset.AutomotiveSignalsExtractor;
import tools.dataset.ContentType;
import tools.dataset.ContentTypeClassifier;
import tools.dataset.DatasetTextHeuristics;
import tools.dataset.ExtractionMode;
import tools.dataset.QualityScorer;
import tools.dataset.product.ProductCode;
import tools.dataset.product.ProductDimensions;
import tools.dataset.product.ProductEntity;
import tools.dataset.product.ProductPageExtractor;
import tools.dataset.product.ProductUrlCandidate;
import tools.dataset.product.ProductUrlDiscoveryService;
import tools.dataset.product.SourceEvidence;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class CrawlService {
    private static final Logger log = LoggerFactory.getLogger(CrawlService.class);
    private static final Pattern TOKEN_SPLIT_PATTERN = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final int TERM_MATCH_TOKEN_THRESHOLD = 2;
    private static final String DEFAULT_STATE_ROOT = ".crawler-state";
    private final PageFetcher fetcher = new PageFetcher();
    private final HtmlExtractor extractor = new HtmlExtractor();
    private final TextChunker chunker = new TextChunker();
    private final JsonlWriter writer = new JsonlWriter();
    private final SitemapSeeder sitemapSeeder = new SitemapSeeder();
    private final QualityEvaluator qualityEvaluator = new QualityEvaluator();
    private final ProductUrlDiscoveryService productUrlDiscoveryService = new ProductUrlDiscoveryService();
    private final ProductPageExtractor productPageExtractor = new ProductPageExtractor();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ContentTypeClassifier contentTypeClassifier = new ContentTypeClassifier();
    private final AutomotiveSignalsExtractor automotiveSignalsExtractor = new AutomotiveSignalsExtractor(objectMapper);
    private final QualityScorer structuredQualityScorer = new QualityScorer();
    private final CrawlerMetrics metrics;
    private final CrawlMetadataService metadataService;
    private final RawPageStorageService rawStorageService;
    private final FrontierSnapshotService frontierSnapshotService;
    private final RunControlRegistry runControlRegistry;
    private final AdminRunTelemetryService adminRunTelemetryService;
    private final SourceRegistryService sourceRegistryService;
    private final AdminTermBankService termBankService;
    private final boolean safeProdGuardrailsEnabled;
    private final int safeProdMaxPages;
    private final int safeProdMaxPagesPerHost;
    private final long safeProdMaxBytesPerHost;
    private final int safeProdMaxDepthPerHost;
    private final int safeProdMinDelayMs;
    private final int safeProdMaxRetries;
    private final int safeProdMaxRuntimeSeconds;
    private final boolean safeProdForceSameHostOnly;
    private final boolean safeProdDisableRetryOnForbidden;
    private static final Set<String> PRODUCT_PART_KEYWORDS = Set.of(
            "amortecedor", "pastilha", "filtro", "disco", "freio", "suspensao",
            "coxim", "rolamento", "vela", "bomba", "correia", "embreagem", "bieleta"
    );

    public CrawlService(
            CrawlerMetrics metrics,
            CrawlMetadataService metadataService,
            RawPageStorageService rawStorageService,
            FrontierSnapshotService frontierSnapshotService,
            RunControlRegistry runControlRegistry,
            AdminRunTelemetryService adminRunTelemetryService,
            SourceRegistryService sourceRegistryService,
            AdminTermBankService termBankService,
            @Value("${crawler.guardrails.safe-prod.enabled:false}") boolean safeProdGuardrailsEnabled,
            @Value("${crawler.guardrails.safe-prod.max-pages:10000}") int safeProdMaxPages,
            @Value("${crawler.guardrails.safe-prod.max-pages-per-host:1000}") int safeProdMaxPagesPerHost,
            @Value("${crawler.guardrails.safe-prod.max-bytes-per-host:157286400}") long safeProdMaxBytesPerHost,
            @Value("${crawler.guardrails.safe-prod.max-depth-per-host:8}") int safeProdMaxDepthPerHost,
            @Value("${crawler.guardrails.safe-prod.min-delay-ms:500}") int safeProdMinDelayMs,
            @Value("${crawler.guardrails.safe-prod.max-retries:2}") int safeProdMaxRetries,
            @Value("${crawler.guardrails.safe-prod.max-runtime-seconds:3600}") int safeProdMaxRuntimeSeconds,
            @Value("${crawler.guardrails.safe-prod.force-same-host-only:true}") boolean safeProdForceSameHostOnly,
            @Value("${crawler.guardrails.safe-prod.disable-retry-on-forbidden:true}") boolean safeProdDisableRetryOnForbidden
    ) {
        this.metrics = metrics;
        this.metadataService = metadataService;
        this.rawStorageService = rawStorageService;
        this.frontierSnapshotService = frontierSnapshotService;
        this.runControlRegistry = runControlRegistry;
        this.adminRunTelemetryService = adminRunTelemetryService;
        this.sourceRegistryService = sourceRegistryService;
        this.termBankService = termBankService;
        this.safeProdGuardrailsEnabled = safeProdGuardrailsEnabled;
        this.safeProdMaxPages = Math.max(1, safeProdMaxPages);
        this.safeProdMaxPagesPerHost = Math.max(1, safeProdMaxPagesPerHost);
        this.safeProdMaxBytesPerHost = Math.max(1L, safeProdMaxBytesPerHost);
        this.safeProdMaxDepthPerHost = Math.max(1, safeProdMaxDepthPerHost);
        this.safeProdMinDelayMs = Math.max(0, safeProdMinDelayMs);
        this.safeProdMaxRetries = Math.max(0, safeProdMaxRetries);
        this.safeProdMaxRuntimeSeconds = Math.max(0, safeProdMaxRuntimeSeconds);
        this.safeProdForceSameHostOnly = safeProdForceSameHostOnly;
        this.safeProdDisableRetryOnForbidden = safeProdDisableRetryOnForbidden;
    }

    public CrawlResult run(CrawlRequest request) {
        return run(request, null, RunObserver.noop());
    }

    public CrawlResult run(CrawlRequest request, RunObserver observer) {
        return run(request, null, observer);
    }

    public CrawlResult run(CrawlRequest request, CrawlRunContext queuedRunContext) {
        return run(request, queuedRunContext, RunObserver.noop());
    }

    public CrawlResult run(CrawlRequest request, CrawlRunContext queuedRunContext, RunObserver observer) {
        RunObserver effectiveObserver = observer == null ? RunObserver.noop() : observer;
        CrawlStats stats = new CrawlStats();
        metrics.jobStarted();
        CrawlMode crawlMode = request == null || request.getCrawlMode() == null ? CrawlMode.DISCOVER : request.getCrawlMode();
        applyStateNamespaceDefaults(request, crawlMode);
        log.info(
                "[crawl-start-enter] queuedRunId={} dataset={} datasetKey={} mode={} namespace={} stateDir={} seeds={} terms={} termsSource={}",
                safeLogValue(queuedRunContext == null ? null : queuedRunContext.runId()),
                safeLogValue(request == null ? null : request.getDatasetName()),
                safeLogValue(request == null ? null : request.getDatasetKey()),
                crawlMode.name(),
                safeLogValue(request == null ? null : request.getStateNamespaceMode()),
                safeLogValue(request == null ? null : request.getStateDir()),
                request == null || request.getSeeds() == null ? 0 : request.getSeeds().size(),
                request == null || request.getTerms() == null ? 0 : request.getTerms().size(),
                safeLogValue(request == null ? null : request.getTermsSource())
        );

        CrawlRunContext runContext = null;
        String outputPath = request.getOutputPath();
        int pagesFetched = 0;
        int chunksWritten = 0;
        String error = null;
        TerminalState terminalState = TerminalState.FAILED;
        String terminalReason = "UNSPECIFIED";
        int seedCount = 0;
        UrlFrontier frontier = null;
        boolean globalContentDedupeEnabled = crawlMode != CrawlMode.DISCOVER;
        boolean productDetailMode = crawlMode == CrawlMode.PRODUCT_DETAIL;
        int maxProductCandidates = Math.max(1, request.getMaxProductCandidates());
        int noCandidateAbortPages = Math.max(200, Math.min(1000, maxProductCandidates));
        String readyOutputPath = "";
        LinkedHashMap<String, ProductUrlCandidate> productCandidates = new LinkedHashMap<>();
        List<ObjectNode> productExtractedSamples = new ArrayList<>();
        long productReadyCount = 0L;
        long productAllCount = 0L;
        List<String> productGateTerms = List.of();
        boolean productCandidateCapReached = false;
        boolean productNoCandidateAbort = false;

        try {
            if (queuedRunContext != null) {
                log.info(
                        "[crawl-start-begin-run] queuedRunId={} dataset={} version={}",
                        safeLogValue(queuedRunContext.runId()),
                        safeLogValue(queuedRunContext.datasetName()),
                        queuedRunContext.datasetVersion()
                );
                runContext = beginRun(request, queuedRunContext, effectiveObserver);
                log.info(
                        "[crawl-start-began] runId={} dataset={} version={}",
                        safeLogValue(runContext.runId()),
                        safeLogValue(runContext.datasetName()),
                        runContext.datasetVersion()
                );
                outputPath = resolveOutputPath(request, runContext);
                if (productDetailMode) {
                    ProductOutputPaths productOutputPaths = resolveProductOutputPaths(outputPath);
                    outputPath = productOutputPaths.allPath();
                    readyOutputPath = productOutputPaths.readyPath();
                }
            }

            applySafeProdGuardrails(request);

            Set<String> terms = normalizeTerms(request.getTerms());
            if (terms.isEmpty()) {
                terminalReason = "INVALID_TERMS";
                return CrawlResult.error(0, 0, outputPath, "No valid terms provided.", stats.toMap());
            }
            termBankService.recordTerms(terms);

            UrlCanonicalizer canonicalizer = new UrlCanonicalizer(
                    request.getAllowedQueryParameters(),
                    request.isDropQueryParameters()
            );
            Set<String> seeds = normalizeSeeds(request.getSeeds(), canonicalizer);
            if (seeds.isEmpty()) {
                terminalReason = "INVALID_SEEDS";
                return CrawlResult.error(0, 0, outputPath, "No valid crawl seeds after canonicalization.", stats.toMap());
            }
            List<String> disallowedHosts = disallowedHosts(seeds, canonicalizer);
            if (!disallowedHosts.isEmpty()) {
                terminalReason = "BLOCKED_HOSTS";
                error = "Host(s) blocked by source registry: " + String.join(", ", disallowedHosts);
                return CrawlResult.error(0, 0, outputPath, error, stats.toMap());
            }
            seedCount = seeds.size();

            if (runContext == null) {
                log.info("[crawl-start-begin-run] queuedRunId= dataset={} version=0", safeLogValue(request == null ? null : request.getDatasetName()));
                runContext = beginRun(request, queuedRunContext, effectiveObserver);
                log.info(
                        "[crawl-start-began] runId={} dataset={} version={}",
                        safeLogValue(runContext.runId()),
                        safeLogValue(runContext.datasetName()),
                        runContext.datasetVersion()
                );
                outputPath = resolveOutputPath(request, runContext);
                if (productDetailMode) {
                    ProductOutputPaths productOutputPaths = resolveProductOutputPaths(outputPath);
                    outputPath = productOutputPaths.allPath();
                    readyOutputPath = productOutputPaths.readyPath();
                }
            }
            sourceRegistryService.captureRunComplianceSnapshots(
                    runContext.runId(),
                    new ArrayList<>(seeds),
                    PageFetcher.USER_AGENT
            );

            Set<String> allowedHosts = request.isSameHostOnly() ? seedHosts(seeds, canonicalizer) : Set.of();
            ScopePolicy scopePolicy = new ScopePolicy(
                    request.getAllowedPathPrefixes(),
                    request.getBlockedPathContains(),
                    request.getBlockedPathPrefixes(),
                    request.getBlockedPathRegexes(),
                    request.getPathBucketLimits()
            );
            frontier = new UrlFrontier(request.getMaxDepth(), canonicalizer, scopePolicy);
            PolitenessManager politeness = new PolitenessManager(request.getDelayMs(), request.getMaxBackoffMs());

            boolean resumed = false;
            Optional<FrontierSnapshotService.SnapshotState> snapshotOpt = frontierSnapshotService.load(request);
            if (snapshotOpt.isPresent()) {
                frontierSnapshotService.restore(snapshotOpt.get(), frontier, scopePolicy, politeness);
                metrics.incrementCounter("crawler.frontier.resume.total");
                resumed = true;
            }
            UrlFrontier.EnqueueResult seedMerge = frontier.addSeedUrls(new ArrayList<>(seeds));
            applyEnqueueStats(stats, seedMerge);
            log.info(
                    "frontier_seed_merge runId={} resumed={} requestedSeeds={} newlyEnqueued={} queueDepth={}",
                    safeLogValue(runContext.runId()),
                    resumed,
                    seeds.size(),
                    seedMerge.enqueued(),
                    frontier.size()
            );
            if (request.isUseSitemaps()) {
                Set<String> sitemapSeeds = sitemapSeeder.discover(
                        new ArrayList<>(seeds),
                        canonicalizer,
                        request.isSameHostOnly(),
                        allowedHosts,
                        stats,
                        request.getMaxSitemapUrls()
                );
                UrlFrontier.EnqueueResult er = frontier.addSitemapUrls(sitemapSeeds);
                applyEnqueueStats(stats, er);
                stats.addSitemapUrlsEnqueued(er.enqueued());
            }

            VisitedUrlStore visitedStore = buildVisitedStore(request);
            ContentHashStore contentHashStore = buildContentHashStore(request);
            if (request.isIncrementalMode()) {
                int seeded = metadataService.seedContentHashesFromLatestVersion(
                        runContext.datasetName(),
                        request.getIncrementalContentHashSeedLimit(),
                        contentHashStore
                );
                if (seeded > 0) {
                    metrics.incrementCounter("crawler.incremental.seeded-content-hash.total", seeded);
                }
            }
            Set<String> writtenChunkHashes = new HashSet<>();
            RobotsTxtManager robots = new RobotsTxtManager(PageFetcher.USER_AGENT);
            Map<String, Integer> hostPages = new HashMap<>();
            Map<String, Long> hostBytes = new HashMap<>();
            long lastSnapshotAt = System.currentTimeMillis();
            long lastSnapshotDequeued = 0L;
            long startedAtMs = System.currentTimeMillis();
            int lastQueueDepth = frontier.size();
            int lastUniqueVisited = visitedStore.size();
            ThreadMXBean threadMxBean = ManagementFactory.getThreadMXBean();
            boolean cpuTimeSupported = threadMxBean.isCurrentThreadCpuTimeSupported();
            long cpuStartedNanos = cpuTimeSupported ? threadMxBean.getCurrentThreadCpuTime() : 0L;

            try (BufferedWriter out = writer.open(outputPath)) {
                while (pagesFetched < request.getMaxPages() && frontier.hasNext()) {
                    if (Thread.currentThread().isInterrupted()) {
                        out.flush();
                        terminalState = TerminalState.CANCELLED;
                        terminalReason = "THREAD_INTERRUPTED";
                        error = "Interrupted.";
                        break;
                    }

                    String limitError = runtimeLimitError(request, startedAtMs, threadMxBean, cpuTimeSupported, cpuStartedNanos);
                    if (limitError != null) {
                        out.flush();
                        error = limitError;
                        terminalState = TerminalState.FAILED;
                        terminalReason = "RUNTIME_LIMIT";
                        metrics.incrementCounter("crawler.job.limits.exceeded.total");
                        break;
                    }

                    RunControlRegistry.ControlSignal controlSignal = runControlRegistry.signal(runContext.runId());
                    if (controlSignal == RunControlRegistry.ControlSignal.CANCEL) {
                        out.flush();
                        terminalState = TerminalState.CANCELLED;
                        terminalReason = "CONTROL_CANCELLED";
                        break;
                    }
                    if (controlSignal == RunControlRegistry.ControlSignal.PAUSE) {
                        out.flush();
                        frontierSnapshotService.saveForced(request, runContext, frontier, scopePolicy, politeness);
                        terminalState = TerminalState.PAUSED;
                        terminalReason = "CONTROL_PAUSED";
                        break;
                    }

                    UrlFrontier.QueueItem item = frontier.next();
                    if (item == null) {
                        terminalReason = "NO_ELIGIBLE_CANDIDATE";
                        break;
                    }
                    stats.incrementDequeued();
                    metrics.incrementCounter("crawler.urls.dequeued.total");
                    try {
                        String url = item.url();
                        String host = canonicalizer.hostOf(url);
                        boolean outsideHostScope = !isHostAllowed(url, allowedHosts, request.isSameHostOnly(), canonicalizer);
                        boolean outsidePathScope = !scopePolicy.isAllowed(url);
                        boolean hostLimitExceeded = isHostLimitExceededBeforeFetch(request, host, item.depth(), hostPages, hostBytes);

                        if (outsideHostScope || outsidePathScope || hostLimitExceeded) {
                            stats.incrementSkippedScope();
                            if (hostLimitExceeded) {
                                stats.incrementSkippedLimits();
                            }
                            metrics.incrementCounter("crawler.urls.skipped.scope.total");
                            continue;
                        }

                        if (!sourceRegistryService.isHostAllowed(host)) {
                            stats.incrementSkippedScope();
                            stats.incrementSkippedCompliance();
                            metrics.incrementCounter("crawler.urls.skipped.compliance.total");
                            continue;
                        }

                        boolean requireRobots = sourceRegistryService.shouldRequireRobots(host);
                        RobotsTxtManager.HostRobotsPolicy robotsPolicy = requireRobots
                                ? robots.policyForUrl(url, stats)
                                : RobotsTxtManager.HostRobotsPolicy.allowAll();
                        if (requireRobots && robotsPolicy.crawlDelayMs() != null) {
                            politeness.setHostDelayOverride(url, robotsPolicy.crawlDelayMs());
                        }
                        if (requireRobots && !robotsPolicy.isAllowed(url)) {
                            stats.incrementSkippedScope();
                            stats.incrementSkippedRobots();
                            metrics.incrementCounter("crawler.urls.skipped.robots.total");
                            continue;
                        }

                        if (!visitedStore.markVisited(url)) {
                            stats.incrementSkippedVisited();
                            metrics.incrementCounter("crawler.urls.skipped.visited.total");
                            if (log.isDebugEnabled()) {
                                log.debug(
                                        "skip_visited datasetKey={} stateDir={} url={}",
                                        safeLogValue(request.getDatasetKey()),
                                        safeLogValue(request.getStateDir()),
                                        safeLogValue(url)
                                );
                            }
                            continue;
                        }
                        if (!scopePolicy.tryAcquireBucket(url)) {
                            stats.incrementSkippedScope();
                            stats.incrementSkippedBucket();
                            metrics.incrementCounter("crawler.urls.skipped.bucket.total");
                            continue;
                        }

                        PageFetcher.FetchResult fetch = fetchWithRetry(url, request, politeness, stats);
                        hostBytes.merge(host, Math.max(0L, fetch.responseBytes()), Long::sum);
                        if (!fetch.success()) {
                            stats.incrementFetchedFail();
                            metrics.incrementCounter("crawler.fetch.failed.final.total");
                            metadataService.recordPage(runContext, new CrawlPageRecord(
                                    url, fetch.statusCode(), false, fetch.latencyMs(), fetch.responseBytes(),
                                    "", null, "", 0, null, "FETCH_" + fetch.failureType().name(),
                                    fetch.originalBytesSha256(), fetch.decodedTextSha256(), fetch.detectedCharset(),
                                    fetch.decodeFallbackUsed(), Instant.now()
                            ));
                            continue;
                        }

                        if (isHostByteLimitExceededAfterFetch(request, host, hostBytes)) {
                            stats.incrementSkippedScope();
                            stats.incrementSkippedLimits();
                            metrics.incrementCounter("crawler.urls.skipped.host-limit.total");
                            metadataService.recordPage(runContext, new CrawlPageRecord(
                                    url, fetch.statusCode(), true, fetch.latencyMs(), fetch.responseBytes(),
                                    "", null, "", 0, null, "HOST_BYTES_LIMIT",
                                    fetch.originalBytesSha256(), fetch.decodedTextSha256(), fetch.detectedCharset(),
                                    fetch.decodeFallbackUsed(), Instant.now()
                            ));
                            continue;
                        }

                        hostPages.merge(host, 1, Integer::sum);
                        stats.incrementFetchedOk();
                        pagesFetched++;
                        String rawPath = rawStorageService.store(request, runContext, url, fetch.contentType(), fetch.body());
                        long extractStartedNanos = System.nanoTime();
                        ExtractedPage page = extractor.extract(url, fetch.body(), fetch.contentType(), request.getExtractors());
                        metrics.recordExtractLatency((System.nanoTime() - extractStartedNanos) / 1_000_000L);
                        applyEnqueueStats(stats, frontier.pushLinks(item.depth(), page.links()));

                        int pageChunks = 0;
                        String reasonSkipped = null;
                        Double qualityScore = null;
                        String contentHash = "";

                        if (productDetailMode) {
                            List<ProductUrlCandidate> discovered = productUrlDiscoveryService.discover(url, fetch.body());
                            int added = 0;
                            for (ProductUrlCandidate candidate : discovered) {
                                if (candidate == null || candidate.canonicalUrl() == null || candidate.canonicalUrl().isBlank()) {
                                    continue;
                                }
                                if (productCandidates.size() >= maxProductCandidates && !productCandidates.containsKey(candidate.canonicalUrl())) {
                                    continue;
                                }
                                ProductUrlCandidate current = productCandidates.get(candidate.canonicalUrl());
                                if (current == null || candidate.score() > current.score()) {
                                    productCandidates.put(candidate.canonicalUrl(), candidate);
                                    added++;
                                }
                            }
                            if (productCandidates.size() >= maxProductCandidates) {
                                productCandidateCapReached = true;
                            }
                            if (productCandidates.isEmpty() && pagesFetched >= noCandidateAbortPages) {
                                productNoCandidateAbort = true;
                                error = "No product candidates discovered after " + pagesFetched + " pages in PRODUCT_DETAIL mode.";
                            }
                            pageChunks = added;
                            qualityScore = round3(Math.min(1d, discovered.size() / 10d));
                            reasonSkipped = discovered.isEmpty() ? "NO_PRODUCT_CANDIDATE" : "PRODUCT_DISCOVERY_OK";
                            stats.incrementExtractedPagesWithText();
                        } else if (page.text().isBlank()) {
                            reasonSkipped = "EMPTY_TEXT";
                        } else if (globalContentDedupeEnabled && !contentHashStore.markIfNew(page.text())) {
                            stats.incrementSkippedDupeContent();
                            metrics.recordDuplicateContent();
                            reasonSkipped = "DUPLICATE_CONTENT";
                        } else {
                            stats.incrementExtractedPagesWithText();
                            metrics.recordContentCandidate();
                            contentHash = sha256(normalizeChunk(page.text()));
                            QualityEvaluator.QualityAssessment quality = qualityEvaluator.assess(
                                    page.title(), page.text(), page.links().size(),
                                    request.getMinChunkChars(), request.getMinQualityScore()
                            );
                            qualityScore = quality.score();
                            if (request.isEnforceQualityGate() && !quality.pass()) {
                                reasonSkipped = quality.reason();
                            } else {
                                List<String> pageMatches = matchTerms(page.text(), terms);
                                if (pageMatches.isEmpty()) {
                                    reasonSkipped = "NO_TERM_MATCH";
                                } else {
                                    List<String> chunks = chunker.chunk(page.text(), request.getChunkSize(), request.getChunkOverlap());
                                    for (String chunk : chunks) {
                                        if (chunk.length() < request.getMinChunkChars()) {
                                            continue;
                                        }
                                        List<String> matched = matchTerms(chunk, terms);
                                        if (matched.isEmpty()) {
                                            continue;
                                        }
                                        String chunkHash = sha256(normalizeChunk(chunk));
                                        if (!writtenChunkHashes.add(chunkHash)) {
                                            stats.incrementSkippedDupeContent();
                                            metrics.incrementCounter("crawler.chunk.duplicate.total");
                                            continue;
                                        }
                                        String chunkId = UUID.randomUUID().toString();
                                        ObjectNode datasetRow = buildDiscoverDatasetRow(
                                                chunkId,
                                                url,
                                                page.title(),
                                                chunk,
                                                matched,
                                                runContext
                                        );
                                        writer.writeAny(out, datasetRow);
                                        metadataService.recordChunk(
                                                runContext,
                                                chunkId,
                                                url,
                                                page.title(),
                                                chunk,
                                                matched,
                                                chunkHash
                                        );
                                        chunksWritten++;
                                        pageChunks++;
                                        stats.incrementChunksWritten();
                                        metrics.recordChunkWritten();
                                    }
                                    if (pageChunks == 0) {
                                        reasonSkipped = "NO_CHUNK_MATCH";
                                    }
                                }
                            }
                        }

                        metadataService.recordPage(runContext, new CrawlPageRecord(
                                url, fetch.statusCode(), true, fetch.latencyMs(), fetch.responseBytes(),
                                rawPath, page.text().isBlank() ? null : page.text().length(), contentHash, pageChunks,
                                qualityScore, reasonSkipped, fetch.originalBytesSha256(), fetch.decodedTextSha256(),
                                fetch.detectedCharset(), fetch.decodeFallbackUsed(), Instant.now()
                        ));
                    } finally {
                        maybeLogProgress(request, stats, frontier, visitedStore);
                        lastQueueDepth = frontier.size();
                        lastUniqueVisited = visitedStore.size();
                        notifyProgress(effectiveObserver, runContext, stats.toMap(), lastQueueDepth, lastUniqueVisited);
                        adminRunTelemetryService.onProgress(runContext, stats.toMap(), lastQueueDepth, lastUniqueVisited);
                        SnapshotStatus status = maybeSnapshot(
                                request, runContext, frontier, scopePolicy, politeness,
                                stats.dequeued(), lastSnapshotDequeued, lastSnapshotAt
                        );
                        lastSnapshotDequeued = status.lastDequeued();
                        lastSnapshotAt = status.lastSavedAtMs();
                    }

                    if (productDetailMode && productNoCandidateAbort) {
                        terminalState = TerminalState.FAILED;
                        terminalReason = "PRODUCT_NO_CANDIDATES";
                        log.warn(
                                "product_discovery_abort_no_candidates runId={} pagesFetched={} maxPages={} candidates={}",
                                safeLogValue(runContext.runId()),
                                pagesFetched,
                                request.getMaxPages(),
                                productCandidates.size()
                        );
                        break;
                    }

                    if (productDetailMode && productCandidateCapReached) {
                        terminalReason = "PRODUCT_CANDIDATE_CAP_REACHED";
                        log.info(
                                "product_discovery_cap_reached runId={} pagesFetched={} candidates={} maxCandidates={}",
                                safeLogValue(runContext.runId()),
                                pagesFetched,
                                productCandidates.size(),
                                maxProductCandidates
                        );
                        break;
                    }
                }

                if ("UNSPECIFIED".equals(terminalReason)) {
                    if (pagesFetched >= request.getMaxPages()) {
                        terminalReason = "MAX_PAGES_REACHED";
                    } else if (!frontier.hasNext()) {
                        terminalReason = "FRONTIER_DRAINED";
                    } else {
                        terminalReason = "LOOP_EXIT";
                    }
                }

                if (productDetailMode
                        && terminalState != TerminalState.CANCELLED
                        && terminalState != TerminalState.PAUSED
                        && error == null) {
                    try (BufferedWriter readyOut = writer.open(readyOutputPath)) {
                        ProductDetailProcessingResult detailResult = processProductDetailStage(
                                request,
                                runContext,
                                terms,
                                canonicalizer,
                                allowedHosts,
                                scopePolicy,
                                politeness,
                                robots,
                                hostPages,
                                hostBytes,
                                productCandidates,
                                out,
                                readyOut,
                                stats
                        );
                        chunksWritten += detailResult.rowsAll();
                        productAllCount = detailResult.rowsAll();
                        productReadyCount = detailResult.rowsReady();
                        productExtractedSamples.addAll(detailResult.samples());
                        productGateTerms = detailResult.terms();
                        termBankService.recordTerms(productGateTerms);
                    }
                    writeProductReports(
                            runContext.runId(),
                            outputPath,
                            readyOutputPath,
                            productCandidates,
                            productExtractedSamples,
                            productAllCount,
                            productReadyCount,
                            productGateTerms
                    );
                }
            }

            if (terminalState == TerminalState.PAUSED || terminalState == TerminalState.CANCELLED) {
                return CrawlResult.ok(
                        pagesFetched,
                        chunksWritten,
                        outputPath,
                        stats.toMap(),
                        runContext.runId(),
                        runContext.datasetName(),
                        runContext.datasetVersion()
                );
            }

            if (chunksWritten <= 0) {
                terminalState = TerminalState.FAILED;
                terminalReason = "ZERO_OUTPUT";
                error = buildZeroOutputError(stats.toMap(), productDetailMode);
                return CrawlResult.error(
                        pagesFetched,
                        chunksWritten,
                        outputPath,
                        error,
                        stats.toMap(),
                        runContext.runId(),
                        runContext.datasetName(),
                        runContext.datasetVersion()
                );
            }

            terminalState = TerminalState.COMPLETED;
            return CrawlResult.ok(
                    pagesFetched,
                    chunksWritten,
                    outputPath,
                    stats.toMap(),
                    runContext.runId(),
                    runContext.datasetName(),
                    runContext.datasetVersion()
            );
        } catch (Exception e) {
            error = e.getMessage();
            terminalState = TerminalState.FAILED;
            terminalReason = "EXCEPTION";
            log.error("crawl_failure error={}", safeLogValue(error));
            return CrawlResult.error(
                    pagesFetched,
                    chunksWritten,
                    outputPath,
                    error,
                    stats.toMap(),
                    runContext == null ? "" : runContext.runId(),
                    runContext == null ? "" : runContext.datasetName(),
                    runContext == null ? 0 : runContext.datasetVersion()
            );
        } finally {
            Map<String, Long> finalStats = stats.toMap();
            if (runContext != null) {
                switch (terminalState) {
                    case COMPLETED -> {
                        metadataService.completeRun(runContext, request, pagesFetched, chunksWritten, outputPath, finalStats);
                        frontierSnapshotService.delete(request);
                    }
                    case PAUSED -> metadataService.pauseRun(runContext, pagesFetched, chunksWritten, outputPath, finalStats);
                    case CANCELLED -> metadataService.cancelRun(runContext, pagesFetched, chunksWritten, outputPath, finalStats);
                    case FAILED -> metadataService.failRun(
                            runContext,
                            pagesFetched,
                            chunksWritten,
                            outputPath,
                            error == null ? "crawl failed" : error,
                            finalStats
                    );
                }
                logCrawlSummary(
                        runContext,
                        crawlMode,
                        terminalState,
                        terminalReason,
                        seedCount,
                        pagesFetched,
                        chunksWritten,
                        frontier,
                        finalStats
                );
                notifyFinished(
                        effectiveObserver,
                        runContext,
                        terminalState.name(),
                        error,
                        finalStats,
                        0,
                        0
                );
                adminRunTelemetryService.onFinished(runContext, terminalState.name(), error, finalStats, 0, 0);
                runControlRegistry.unregister(runContext.runId());
                MDC.remove("runId");
            }
            metrics.jobFinished(terminalState == TerminalState.COMPLETED);
        }
    }

    private static void notifyStarted(RunObserver observer, CrawlRunContext runContext, CrawlRequest request) {
        try {
            observer.onStarted(runContext, request);
        } catch (Exception ignored) {
        }
    }

    private CrawlRunContext beginRun(CrawlRequest request, CrawlRunContext queuedRunContext, RunObserver observer) {
        CrawlRunContext runContext = metadataService.startRun(request, queuedRunContext);
        MDC.put("runId", runContext.runId());
        runControlRegistry.registerRunning(runContext.runId());
        notifyStarted(observer, runContext, request);
        adminRunTelemetryService.onStarted(runContext, request);
        return runContext;
    }

    private static void notifyProgress(
            RunObserver observer,
            CrawlRunContext runContext,
            Map<String, Long> stats,
            int queueDepth,
            int uniqueVisited
    ) {
        try {
            observer.onProgress(runContext, stats, queueDepth, uniqueVisited);
        } catch (Exception ignored) {
        }
    }

    private static void notifyFinished(
            RunObserver observer,
            CrawlRunContext runContext,
            String terminalStatus,
            String error,
            Map<String, Long> stats,
            int queueDepth,
            int uniqueVisited
    ) {
        try {
            observer.onFinished(runContext, terminalStatus, error, stats, queueDepth, uniqueVisited);
        } catch (Exception ignored) {
        }
    }

    private static void logCrawlSummary(
            CrawlRunContext runContext,
            CrawlMode crawlMode,
            TerminalState terminalState,
            String terminalReason,
            int seedCount,
            int pagesFetched,
            int chunksWritten,
            UrlFrontier frontier,
            Map<String, Long> stats
    ) {
        if (runContext == null) {
            return;
        }
        int frontierRemaining = frontier == null ? 0 : Math.max(0, frontier.size());
        long enqueued = statValue(stats, "enqueued");
        long discovered = enqueued;
        long blocked = statValue(stats, "skippedScope");
        long deduped = statValue(stats, "skippedVisited") + statValue(stats, "skippedDupeContent");
        long fetchedFail = statValue(stats, "fetchedFail");
        String reason = terminalReason == null || terminalReason.isBlank() ? "UNSPECIFIED" : terminalReason;
        log.info(
                "[crawl-summary] runId={} status={} reason={} mode={} dataset={} version={} seeds={} enqueued={} fetched={} discovered={} blocked={} deduped={} dlq={} fetchedFail={} chunks={} frontierRemaining={}",
                safeLogValue(runContext.runId()),
                terminalState == null ? "UNKNOWN" : terminalState.name(),
                safeLogValue(reason),
                crawlMode == null ? CrawlMode.DISCOVER.name() : crawlMode.name(),
                safeLogValue(runContext.datasetName()),
                runContext.datasetVersion(),
                Math.max(0, seedCount),
                enqueued,
                pagesFetched,
                discovered,
                blocked,
                deduped,
                0,
                fetchedFail,
                chunksWritten,
                frontierRemaining
        );
    }

    private static long statValue(Map<String, Long> stats, String key) {
        if (stats == null || key == null) {
            return 0L;
        }
        Long value = stats.get(key);
        return value == null ? 0L : value;
    }

    public interface RunObserver {
        default void onStarted(CrawlRunContext runContext, CrawlRequest request) {
        }

        default void onProgress(
                CrawlRunContext runContext,
                Map<String, Long> stats,
                int queueDepth,
                int uniqueVisited
        ) {
        }

        default void onFinished(
                CrawlRunContext runContext,
                String terminalStatus,
                String error,
                Map<String, Long> stats,
                int queueDepth,
                int uniqueVisited
        ) {
        }

        static RunObserver noop() {
            return new RunObserver() {
            };
        }
    }

    private SnapshotStatus maybeSnapshot(
            CrawlRequest request,
            CrawlRunContext runContext,
            UrlFrontier frontier,
            ScopePolicy scopePolicy,
            PolitenessManager politeness,
            long dequeued,
            long lastDequeued,
            long lastSavedAtMs
    ) {
        if (!request.isFrontierSnapshotEnabled()) {
            return new SnapshotStatus(lastSavedAtMs, lastDequeued);
        }
        long now = System.currentTimeMillis();
        boolean byUrls = (dequeued - lastDequeued) >= request.getFrontierSnapshotEveryUrls();
        boolean byTime = (now - lastSavedAtMs) >= (request.getFrontierSnapshotEverySeconds() * 1000L);
        if (byUrls || byTime) {
            frontierSnapshotService.save(request, runContext, frontier, scopePolicy, politeness);
            return new SnapshotStatus(now, dequeued);
        }
        return new SnapshotStatus(lastSavedAtMs, lastDequeued);
    }

    private static boolean isHostLimitExceededBeforeFetch(
            CrawlRequest request,
            String host,
            int depth,
            Map<String, Integer> hostPages,
            Map<String, Long> hostBytes
    ) {
        if (host == null || host.isBlank()) {
            return false;
        }
        if (request.getMaxDepthPerHost() > 0 && depth > request.getMaxDepthPerHost()) {
            return true;
        }
        if (request.getMaxPagesPerHost() > 0 && hostPages.getOrDefault(host, 0) >= request.getMaxPagesPerHost()) {
            return true;
        }
        return request.getMaxBytesPerHost() > 0 && hostBytes.getOrDefault(host, 0L) >= request.getMaxBytesPerHost();
    }

    private static boolean isHostByteLimitExceededAfterFetch(CrawlRequest request, String host, Map<String, Long> hostBytes) {
        if (host == null || host.isBlank() || request.getMaxBytesPerHost() <= 0) {
            return false;
        }
        return hostBytes.getOrDefault(host, 0L) > request.getMaxBytesPerHost();
    }

    private String resolveOutputPath(CrawlRequest request, CrawlRunContext runContext) {
        String value = request.getOutputPath();
        String dataset = runContext.datasetName();
        String versionToken = String.format("v%04d", Math.max(1, runContext.datasetVersion()));
        if (value.contains("{dataset}") || value.contains("{version}")) {
            return value.replace("{dataset}", dataset).replace("{version}", versionToken);
        }
        if (!request.isOutputPathVersioned()) {
            return value;
        }
        int dot = value.lastIndexOf('.');
        return dot > 0 ? value.substring(0, dot) + "-" + versionToken + value.substring(dot) : value + "-" + versionToken;
    }

    private ProductOutputPaths resolveProductOutputPaths(String baseOutputPath) {
        String raw = baseOutputPath == null || baseOutputPath.isBlank() ? "datasets/dataset.jsonl" : baseOutputPath.trim();
        int dot = raw.lastIndexOf('.');
        String stem = dot > 0 ? raw.substring(0, dot) : raw;
        if (stem.endsWith(".product.all")) {
            String readyStem = stem.substring(0, stem.length() - ".product.all".length()) + ".product.ready.marketplace-ml";
            return new ProductOutputPaths(stem + ".jsonl", readyStem + ".jsonl");
        }
        return new ProductOutputPaths(
                stem + ".product.all.jsonl",
                stem + ".product.ready.marketplace-ml.jsonl"
        );
    }

    private ProductDetailProcessingResult processProductDetailStage(
            CrawlRequest request,
            CrawlRunContext runContext,
            Set<String> terms,
            UrlCanonicalizer canonicalizer,
            Set<String> allowedHosts,
            ScopePolicy scopePolicy,
            PolitenessManager politeness,
            RobotsTxtManager robots,
            Map<String, Integer> hostPages,
            Map<String, Long> hostBytes,
            Map<String, ProductUrlCandidate> productCandidates,
            BufferedWriter allOut,
            BufferedWriter readyOut,
            CrawlStats stats
    ) throws Exception {
        if (productCandidates == null || productCandidates.isEmpty()) {
            return new ProductDetailProcessingResult(0L, 0L, List.of(), List.of());
        }

        List<ProductUrlCandidate> orderedCandidates = new ArrayList<>(productCandidates.values());
        orderedCandidates.sort((left, right) -> {
            int byScore = Double.compare(right.score(), left.score());
            if (byScore != 0) {
                return byScore;
            }
            return DatasetTextHeuristics.safe(left.canonicalUrl()).compareTo(DatasetTextHeuristics.safe(right.canonicalUrl()));
        });

        int maxDetails = Math.max(1, request.getMaxProductDetails());
        int processed = 0;
        long rowsAll = 0L;
        long rowsReady = 0L;
        List<ObjectNode> samples = new ArrayList<>();
        List<String> sortedTerms = terms == null ? List.of() : terms.stream().sorted().toList();
        Set<String> termSet = new LinkedHashSet<>(sortedTerms);
        LinkedHashSet<String> gateTerms = new LinkedHashSet<>(sortedTerms);

        for (ProductUrlCandidate candidate : orderedCandidates) {
            if (candidate == null || candidate.canonicalUrl() == null || candidate.canonicalUrl().isBlank()) {
                continue;
            }
            if (processed >= maxDetails) {
                break;
            }
            String url = candidate.canonicalUrl();
            String host = canonicalizer.hostOf(url);
            boolean outsideHostScope = !isHostAllowed(url, allowedHosts, request.isSameHostOnly(), canonicalizer);
            boolean outsidePathScope = !scopePolicy.isAllowed(url);
            boolean hostLimitExceeded = isHostLimitExceededBeforeFetch(request, host, 0, hostPages, hostBytes);
            if (outsideHostScope || outsidePathScope || hostLimitExceeded) {
                stats.incrementSkippedScope();
                if (hostLimitExceeded) {
                    stats.incrementSkippedLimits();
                }
                continue;
            }
            if (!sourceRegistryService.isHostAllowed(host)) {
                stats.incrementSkippedScope();
                stats.incrementSkippedCompliance();
                continue;
            }

            boolean requireRobots = sourceRegistryService.shouldRequireRobots(host);
            RobotsTxtManager.HostRobotsPolicy robotsPolicy = requireRobots
                    ? robots.policyForUrl(url, stats)
                    : RobotsTxtManager.HostRobotsPolicy.allowAll();
            if (requireRobots && robotsPolicy.crawlDelayMs() != null) {
                politeness.setHostDelayOverride(url, robotsPolicy.crawlDelayMs());
            }
            if (requireRobots && !robotsPolicy.isAllowed(url)) {
                stats.incrementSkippedScope();
                stats.incrementSkippedRobots();
                continue;
            }

            PageFetcher.FetchResult fetch = fetchWithRetry(url, request, politeness, stats);
            hostBytes.merge(host, Math.max(0L, fetch.responseBytes()), Long::sum);
            if (!fetch.success()) {
                continue;
            }
            if (isHostByteLimitExceededAfterFetch(request, host, hostBytes)) {
                stats.incrementSkippedScope();
                stats.incrementSkippedLimits();
                continue;
            }
            hostPages.merge(host, 1, Integer::sum);
            processed++;

            ProductEntity entity = productPageExtractor.extract(candidate.sourceUrl(), candidate.canonicalUrl(), fetch.body());
            ObjectNode row = buildProductDatasetRow(entity, runContext, sortedTerms);
            if (!termSet.isEmpty()) {
                String termText = row.path("title").asText("") + " " + row.path("chunk").asText("") + " " + row.path("brand").asText("");
                List<String> termHits = matchTerms(termText, termSet);
                if (termHits.isEmpty()) {
                    continue;
                }
            }
            accumulateProductGateTerms(row, gateTerms);
            writer.writeAny(allOut, row);
            rowsAll++;
            stats.incrementChunksWritten();
            metrics.recordChunkWritten();

            if (entity.readyMarketplaceMl()) {
                writer.writeAny(readyOut, row);
                rowsReady++;
            }

            String chunk = row.path("chunk").asText("");
            if (!chunk.isBlank()) {
                String chunkHash = sha256(normalizeChunk(chunk));
                metadataService.recordChunk(
                        runContext,
                        row.path("id").asText(""),
                        row.path("url").asText(""),
                        row.path("title").asText(""),
                        chunk,
                        sortedTerms,
                        chunkHash
                );
            }

            if (samples.size() < 120) {
                ObjectNode sample = objectMapper.createObjectNode();
                sample.put("id", row.path("id").asText(""));
                sample.put("url", row.path("url").asText(""));
                sample.put("title", row.path("title").asText(""));
                sample.put("brand", row.path("brand").asText(""));
                sample.put("priceText", buildPriceText(row.path("price")));
                sample.put("qualityScore", row.path("qualityScore").asDouble(0d));
                sample.put("readyMarketplaceMl", row.path("ready").path("marketplaceMl").asBoolean(false));
                sample.put("highConfidenceJsonLd", row.path("ready").path("highConfidenceJsonLd").asBoolean(false));
                sample.put("hasUsefulCode", row.path("ready").path("hasUsefulCode").asBoolean(false));
                sample.put("hasThreeDimensions", row.path("ready").path("hasThreeDimensions").asBoolean(false));
                sample.put("imageCount", row.path("images").size());
                sample.put("codesCount", row.path("signals").path("codes").size());
                sample.put("evidenceCount", row.path("evidence").size());
                samples.add(sample);
            }
        }
        return new ProductDetailProcessingResult(rowsAll, rowsReady, List.copyOf(samples), List.copyOf(gateTerms));
    }

    private ObjectNode buildProductDatasetRow(
            ProductEntity entity,
            CrawlRunContext runContext,
            List<String> terms
    ) {
        ProductEntity safeEntity = entity == null
                ? new ProductEntity(
                "",
                "",
                "",
                "",
                "",
                "",
                null,
                "",
                List.of(),
                List.of(),
                ProductDimensions.empty(),
                List.of(),
                false,
                0d
        )
                : entity;
        String now = Instant.now().toString();
        String chunk = DatasetTextHeuristics.compactWhitespace(
                (safeEntity.description() == null || safeEntity.description().isBlank())
                        ? safeEntity.name()
                        : safeEntity.description()
        );
        ObjectNode row = objectMapper.createObjectNode();
        row.put("id", safeEntity.id());
        row.put("url", safeEntity.canonicalUrl());
        row.put("title", safeEntity.name());
        row.put("chunk", chunk);
        ArrayNode termsNode = row.putArray("terms");
        if (terms != null) {
            for (String term : terms) {
                if (term != null && !term.isBlank()) {
                    termsNode.add(term);
                }
            }
        }
        row.put("ts", now);
        row.put("runId", runContext.runId());
        row.put("dataset", runContext.datasetName());
        row.put("datasetVersion", runContext.datasetVersion());
        row.put("contentType", "PRODUCT");
        row.put("extractionMode", "DISCOVER");
        row.put("qualityScore", round3(safeEntity.confidence()));

        row.put("sourceUrl", safeEntity.sourceUrl());
        row.put("canonicalUrl", safeEntity.canonicalUrl());
        row.put("name", safeEntity.name());
        row.put("brand", safeEntity.brand());
        if (safeEntity.price() != null) {
            ObjectNode price = row.putObject("price");
            price.put("value", safeEntity.price());
            price.put("currency", DatasetTextHeuristics.safe(safeEntity.currency()));
        }

        ArrayNode imageArray = row.putArray("images");
        if (safeEntity.images() != null) {
            for (String image : safeEntity.images()) {
                if (image != null && !image.isBlank()) {
                    imageArray.add(image);
                }
            }
        }

        row.set("signals", buildSignalsNode(safeEntity, chunk));
        row.set("evidence", buildEvidenceNode(safeEntity.evidence()));
        ObjectNode ready = row.putObject("ready");
        ready.put("marketplaceMl", safeEntity.readyMarketplaceMl());
        ready.put("highConfidenceJsonLd", safeEntity.highConfidenceJsonLd());
        ready.put("evidenceSources", safeEntity.evidenceSourceCount());
        ready.put("hasUsefulCode", safeEntity.hasUsefulCode());
        ready.put("hasThreeDimensions", safeEntity.dimensions() != null && safeEntity.dimensions().isThreeDimensional());
        return row;
    }

    private static void accumulateProductGateTerms(ObjectNode row, Set<String> gateTerms) {
        if (row == null || gateTerms == null) {
            return;
        }
        collectTerms(row.path("terms"), gateTerms);
        collectTerms(row.path("signals").path("partKeywords"), gateTerms);
        collectTerms(row.path("signals").path("partNumbersDetected"), gateTerms);
        collectTerms(row.path("signals").path("brandsDetected"), gateTerms);
        collectTerms(row.path("signals").path("vehicleBrands"), gateTerms);
        collectTerm(row.path("brand").asText(""), gateTerms);
        collectTerm(row.path("title").asText(""), gateTerms);
    }

    private static void collectTerms(com.fasterxml.jackson.databind.JsonNode node, Set<String> gateTerms) {
        if (node == null || !node.isArray()) {
            return;
        }
        for (com.fasterxml.jackson.databind.JsonNode item : node) {
            collectTerm(item == null ? "" : item.asText(""), gateTerms);
        }
    }

    private static void collectTerm(String raw, Set<String> gateTerms) {
        String normalized = normalizeForTokenMatch(raw);
        if (normalized.isBlank()) {
            return;
        }
        for (String token : tokenize(normalized)) {
            if (token.length() >= 3) {
                gateTerms.add(token);
            }
        }
    }

    private ObjectNode buildSignalsNode(ProductEntity entity, String text) {
        ObjectNode signals = objectMapper.createObjectNode();
        ArrayNode brandsDetected = signals.putArray("brandsDetected");
        ArrayNode brandMentions = signals.putArray("brandMentions");
        ArrayNode vehicleBrands = signals.putArray("vehicleBrands");
        ArrayNode lowConfidence = signals.putArray("lowConfidenceBrandMentions");
        if (entity.brand() != null && !entity.brand().isBlank()) {
            brandsDetected.add(entity.brand());
            brandMentions.add(entity.brand());
            vehicleBrands.add(entity.brand());
        }
        signals.set("brandContextEvidence", objectMapper.valueToTree(List.of("product_detail")));
        signals.set("yearsDetected", objectMapper.valueToTree(DatasetTextHeuristics.detectYears(text)));
        signals.set("modelsDetected", objectMapper.valueToTree(List.of()));

        List<String> normalizedParts = new ArrayList<>();
        String normalizedText = DatasetTextHeuristics.normalizeForSearch(text);
        for (String keyword : PRODUCT_PART_KEYWORDS) {
            if (normalizedText.contains(DatasetTextHeuristics.normalizeForSearch(keyword))) {
                normalizedParts.add(keyword);
            }
        }
        normalizedParts.sort(String::compareTo);
        signals.set("partKeywords", objectMapper.valueToTree(normalizedParts));

        List<String> partNumbers = new ArrayList<>();
        ArrayNode codesArray = signals.putArray("codes");
        if (entity.codes() != null) {
            for (ProductCode code : entity.codes()) {
                if (code == null || code.value() == null || code.value().isBlank()) {
                    continue;
                }
                ObjectNode codeNode = codesArray.addObject();
                codeNode.put("type", code.type());
                codeNode.put("value", code.value());
                if (code.brand() != null && !code.brand().isBlank()) {
                    codeNode.put("brand", code.brand());
                }
                codeNode.put("confidence", code.confidence());
                codeNode.put("provenance", code.provenance());
                if (!"GTIN".equals(code.type()) && !"EAN".equals(code.type())) {
                    partNumbers.add(code.value());
                }
            }
        }
        partNumbers.sort(String::compareTo);
        signals.set("partNumbersDetected", objectMapper.valueToTree(partNumbers));
        signals.set("lowConfidenceBrandMentions", lowConfidence);

        ProductDimensions dimensions = entity.dimensions() == null ? ProductDimensions.empty() : entity.dimensions();
        ObjectNode dimensionsNode = signals.putObject("dimensions");
        if (dimensions.lengthMm() != null) {
            dimensionsNode.put("lengthMm", dimensions.lengthMm());
        }
        if (dimensions.widthMm() != null) {
            dimensionsNode.put("widthMm", dimensions.widthMm());
        }
        if (dimensions.heightMm() != null) {
            dimensionsNode.put("heightMm", dimensions.heightMm());
        }
        if (dimensions.weightG() != null) {
            dimensionsNode.put("weightG", dimensions.weightG());
        }
        dimensionsNode.put("source", DatasetTextHeuristics.safe(dimensions.source()));
        dimensionsNode.put("confidence", round3(dimensions.confidence()));
        return signals;
    }

    private ObjectNode buildDiscoverDatasetRow(
            String chunkId,
            String url,
            String title,
            String chunk,
            List<String> matchedTerms,
            CrawlRunContext runContext
    ) {
        ObjectNode row = objectMapper.createObjectNode();
        row.put("id", DatasetTextHeuristics.safe(chunkId));
        row.put("url", DatasetTextHeuristics.safe(url));
        row.put("title", DatasetTextHeuristics.safe(title));
        row.put("chunk", DatasetTextHeuristics.safe(chunk));
        ArrayNode termsNode = row.putArray("terms");
        if (matchedTerms != null) {
            for (String term : matchedTerms) {
                if (term != null && !term.isBlank()) {
                    termsNode.add(term);
                }
            }
        }
        row.put("ts", Instant.now().toString());
        row.put("runId", runContext == null ? "" : DatasetTextHeuristics.safe(runContext.runId()));
        row.put("dataset", runContext == null ? "" : DatasetTextHeuristics.safe(runContext.datasetName()));
        row.put("datasetVersion", runContext == null ? 0 : Math.max(0, runContext.datasetVersion()));

        List<String> safeTerms = matchedTerms == null ? List.of() : matchedTerms;
        ContentType contentType = ContentType.UNKNOWN;
        AutomotiveSignalsExtractor.Signals signals = AutomotiveSignalsExtractor.Signals.empty();
        double qualityScore = 0d;
        try {
            contentType = contentTypeClassifier.classify(title, chunk, url);
            signals = automotiveSignalsExtractor.extract(
                    title,
                    chunk,
                    safeTerms,
                    contentType,
                    ExtractionMode.DISCOVER
            );
            qualityScore = structuredQualityScorer.score(chunk, contentType, signals, ExtractionMode.DISCOVER);
        } catch (Exception e) {
            log.debug(
                    "discover_chunk_enrichment_failed url={} chunkId={} error={}",
                    safeLogValue(url),
                    safeLogValue(chunkId),
                    safeLogValue(e.getMessage())
            );
        }
        row.put("contentType", contentType.name());
        row.put("extractionMode", ExtractionMode.DISCOVER.name());
        row.put("qualityScore", round3(qualityScore));
        row.set("signals", automotiveSignalsExtractor.toJson(signals));
        return row;
    }

    private ArrayNode buildEvidenceNode(List<SourceEvidence> evidence) {
        ArrayNode array = objectMapper.createArrayNode();
        if (evidence == null) {
            return array;
        }
        for (SourceEvidence item : evidence) {
            if (item == null) {
                continue;
            }
            ObjectNode node = array.addObject();
            node.put("attribute", DatasetTextHeuristics.safe(item.attribute()));
            node.put("source", DatasetTextHeuristics.safe(item.source()));
            node.put("fieldPath", DatasetTextHeuristics.safe(item.fieldPath()));
            node.put("snippet", DatasetTextHeuristics.safe(item.snippet()));
            node.put("confidence", round3(item.confidence()));
            node.put("url", DatasetTextHeuristics.safe(item.url()));
        }
        return array;
    }

    private void writeProductReports(
            String runId,
            String allOutputPath,
            String readyOutputPath,
            Map<String, ProductUrlCandidate> productCandidates,
            List<ObjectNode> extractedSamples,
            long rowsAll,
            long rowsReady,
            List<String> gateTerms
    ) {
        try {
            Path reportsDir = Paths.get("reports");
            Files.createDirectories(reportsDir);

            ObjectNode candidatesRoot = objectMapper.createObjectNode();
            candidatesRoot.put("runId", DatasetTextHeuristics.safe(runId));
            candidatesRoot.put("generatedAt", Instant.now().toString());
            candidatesRoot.put("totalCandidates", productCandidates == null ? 0 : productCandidates.size());
            ArrayNode candidatesArray = candidatesRoot.putArray("candidates");
            if (productCandidates != null) {
                List<ProductUrlCandidate> ordered = new ArrayList<>(productCandidates.values());
                ordered.sort((left, right) -> {
                    int byScore = Double.compare(right.score(), left.score());
                    if (byScore != 0) {
                        return byScore;
                    }
                    return DatasetTextHeuristics.safe(left.canonicalUrl()).compareTo(DatasetTextHeuristics.safe(right.canonicalUrl()));
                });
                int limit = Math.min(500, ordered.size());
                for (int i = 0; i < limit; i++) {
                    ProductUrlCandidate candidate = ordered.get(i);
                    ObjectNode node = candidatesArray.addObject();
                    node.put("sourceUrl", DatasetTextHeuristics.safe(candidate.sourceUrl()));
                    node.put("candidateUrl", DatasetTextHeuristics.safe(candidate.candidateUrl()));
                    node.put("canonicalUrl", DatasetTextHeuristics.safe(candidate.canonicalUrl()));
                    node.put("anchorText", DatasetTextHeuristics.safe(candidate.anchorText()));
                    node.put("score", round3(candidate.score()));
                    node.set("reasons", objectMapper.valueToTree(candidate.reasons() == null ? List.of() : candidate.reasons()));
                }
            }
            Path candidatesPath = reportsDir.resolve("product-candidates-" + DatasetTextHeuristics.safe(runId) + ".json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(candidatesPath.toFile(), candidatesRoot);

            ObjectNode extractedRoot = objectMapper.createObjectNode();
            extractedRoot.put("runId", DatasetTextHeuristics.safe(runId));
            extractedRoot.put("generatedAt", Instant.now().toString());
            extractedRoot.put("allOutputPath", DatasetTextHeuristics.safe(allOutputPath));
            extractedRoot.put("readyOutputPath", DatasetTextHeuristics.safe(readyOutputPath));
            extractedRoot.put("rowsAll", rowsAll);
            extractedRoot.put("rowsReady", rowsReady);
            extractedRoot.put("readyRate", rowsAll <= 0 ? 0d : round3(rowsReady / (double) rowsAll));
            ArrayNode gateTermsNode = extractedRoot.putArray("gateTerms");
            if (gateTerms != null) {
                for (String term : gateTerms) {
                    if (term != null && !term.isBlank()) {
                        gateTermsNode.add(term);
                    }
                }
            }
            ArrayNode samples = extractedRoot.putArray("samples");
            if (extractedSamples != null) {
                for (ObjectNode sample : extractedSamples) {
                    samples.add(sample);
                }
            }
            Path extractedPath = reportsDir.resolve("product-extracted-" + DatasetTextHeuristics.safe(runId) + ".json");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(extractedPath.toFile(), extractedRoot);
        } catch (Exception e) {
            log.warn("product_reports_write_failed runId={} error={}", safeLogValue(runId), safeLogValue(e.getMessage()));
        }
    }

    private static double round3(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        return Math.round(Math.max(0d, Math.min(1d, value)) * 1000d) / 1000d;
    }

    private record ProductOutputPaths(String allPath, String readyPath) {
    }

    private record ProductDetailProcessingResult(
            long rowsAll,
            long rowsReady,
            List<ObjectNode> samples,
            List<String> terms
    ) {
    }

    private PageFetcher.FetchResult fetchWithRetry(String url, CrawlRequest request, PolitenessManager politeness, CrawlStats stats) {
        PageFetcher.FetchResult lastFetch = PageFetcher.FetchResult.unsuccessful(
                0, "", null, PageFetcher.FetchFailureType.NETWORK, 0, 0L, "", "", "", false
        );
        int maxAttempts = Math.max(1, request.getMaxRetries() + 1);
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            if (Thread.currentThread().isInterrupted()) {
                return PageFetcher.FetchResult.unsuccessful(
                        0, "", null, PageFetcher.FetchFailureType.INTERRUPTED, 0, 0L, "", "", "", false
                );
            }
            politeness.awaitTurn(url);
            lastFetch = fetcher.fetch(
                    url,
                    request.getFetchConnectTimeoutMs(),
                    request.getFetchRequestTimeoutMs(),
                    request.getFetchReadTimeoutMs()
            );
            stats.incrementStatus(lastFetch.statusCode());
            metrics.recordFetch(url, lastFetch);
            politeness.onResponse(url, lastFetch.statusCode(), lastFetch.retryAfterMs());
            if (lastFetch.success()) {
                return lastFetch;
            }
            PageFetcher.RetryDecision retry = decideRetry(lastFetch, request, attempt, maxAttempts);
            if (!retry.retry()) {
                return lastFetch;
            }
            metrics.incrementCounter("crawler.fetch.retry.total", 1);
            sleepMs(retry.delayMs());
            if (Thread.currentThread().isInterrupted()) {
                return PageFetcher.FetchResult.unsuccessful(
                        0, "", null, PageFetcher.FetchFailureType.INTERRUPTED, 0, 0L, "", "", "", false
                );
            }
        }
        return lastFetch;
    }

    private PageFetcher.RetryDecision decideRetry(PageFetcher.FetchResult fetch, CrawlRequest request, int attempt, int maxAttempts) {
        if (attempt >= maxAttempts - 1) {
            return PageFetcher.RetryDecision.noRetry();
        }
        int status = fetch.statusCode();
        if (status == 429 || status == 503 || status >= 500 || status == 408 || status == 425) {
            long retryAfter = fetch.retryAfterMs() == null ? 0L : fetch.retryAfterMs();
            long base = (long) request.getRetrySlowDelayMs() * (attempt + 1L);
            return new PageFetcher.RetryDecision(true, PageFetcher.RetryClass.SLOW, Math.max(base, retryAfter));
        }
        if (status == 403) {
            if (!request.isRetryOnForbidden()) {
                return PageFetcher.RetryDecision.noRetry();
            }
            return new PageFetcher.RetryDecision(true, PageFetcher.RetryClass.SLOW, (long) request.getRetrySlowDelayMs() * (attempt + 1L));
        }
        if (fetch.failureType() == PageFetcher.FetchFailureType.TIMEOUT || fetch.failureType() == PageFetcher.FetchFailureType.NETWORK) {
            return new PageFetcher.RetryDecision(true, PageFetcher.RetryClass.FAST, (long) request.getRetryFastDelayMs() * (attempt + 1L));
        }
        return PageFetcher.RetryDecision.noRetry();
    }

    private static void sleepMs(long delayMs) {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String runtimeLimitError(
            CrawlRequest request,
            long startedAtMs,
            ThreadMXBean threadMxBean,
            boolean cpuTimeSupported,
            long cpuStartedNanos
    ) {
        if (request.getMaxRuntimeSeconds() > 0) {
            long elapsedMs = System.currentTimeMillis() - startedAtMs;
            long maxMs = request.getMaxRuntimeSeconds() * 1000L;
            if (elapsedMs > maxMs) {
                return "Runtime limit exceeded (" + request.getMaxRuntimeSeconds() + "s).";
            }
        }
        if (request.getMaxMemoryBytes() > 0L) {
            Runtime rt = Runtime.getRuntime();
            long usedBytes = rt.totalMemory() - rt.freeMemory();
            if (usedBytes > request.getMaxMemoryBytes()) {
                return "Memory limit exceeded (" + request.getMaxMemoryBytes() + " bytes).";
            }
        }
        if (request.getMaxCpuTimeSeconds() > 0) {
            if (!cpuTimeSupported) {
                return null;
            }
            long currentCpuNanos = threadMxBean.getCurrentThreadCpuTime();
            long cpuElapsedNanos = Math.max(0L, currentCpuNanos - cpuStartedNanos);
            long maxCpuNanos = request.getMaxCpuTimeSeconds() * 1_000_000_000L;
            if (cpuElapsedNanos > maxCpuNanos) {
                return "CPU time limit exceeded (" + request.getMaxCpuTimeSeconds() + "s).";
            }
        }
        return null;
    }

    private void maybeLogProgress(CrawlRequest request, CrawlStats stats, UrlFrontier frontier, VisitedUrlStore visitedStore) {
        metrics.updateQueueDepth(frontier.size());
        metrics.updateUniqueVisited(visitedStore.size());
        int every = request.getProgressLogEvery();
        if (every <= 0) {
            return;
        }
        if (stats.dequeued() > 0 && stats.dequeued() % every == 0) {
            log.info("crawl_progress {}", stats.progressLine(frontier.size(), visitedStore.size()));
        }
    }

    private void applyEnqueueStats(CrawlStats stats, UrlFrontier.EnqueueResult result) {
        if (result == null) {
            return;
        }
        stats.addEnqueued(result.enqueued());
        stats.addSkippedAsset(result.skippedAsset());
        stats.addSkippedScope(result.skippedScope());
        metrics.incrementCounter("crawler.urls.enqueued.total", result.enqueued());
        metrics.incrementCounter("crawler.urls.skipped.asset.total", result.skippedAsset());
        metrics.incrementCounter("crawler.urls.skipped.scope.total", result.skippedScope());
    }

    private void applyStateNamespaceDefaults(CrawlRequest request, CrawlMode crawlMode) {
        if (request == null) {
            return;
        }
        String datasetKey = resolveDatasetKey(request, crawlMode);
        request.setDatasetKey(datasetKey);
        String namespace = normalizeStateNamespaceMode(request.getStateNamespaceMode(), datasetKey);
        request.setStateNamespaceMode(namespace);
        if ("EPHEMERAL".equals(namespace)) {
            request.setPersistState(false);
            request.setResumeCrawl(false);
            request.setStateDir("");
            request.setFrontierSnapshotEnabled(false);
            request.setFrontierSnapshotPath("");
            return;
        }
        request.setPersistState(true);
        String currentStateDir = request.getStateDir() == null ? "" : request.getStateDir().trim();
        String normalizedStateDir = currentStateDir.replace('\\', '/');
        if (currentStateDir.isBlank()
                || DEFAULT_STATE_ROOT.equalsIgnoreCase(normalizedStateDir)
                || (normalizedStateDir.startsWith(DEFAULT_STATE_ROOT + "/")
                && !normalizedStateDir.startsWith(DEFAULT_STATE_ROOT + "/datasets/")
                && !normalizedStateDir.startsWith(DEFAULT_STATE_ROOT + "/seeds/"))) {
            String dir = switch (namespace) {
                case "DATASET" -> DEFAULT_STATE_ROOT + "/datasets/" + sanitizeStateSegment(datasetKey);
                case "SEED_HASH" -> DEFAULT_STATE_ROOT + "/seeds/" + seedFingerprint(request);
                default -> "";
            };
            request.setStateDir(dir);
        }
    }

    private static String normalizeStateNamespaceMode(String rawMode, String datasetKey) {
        String normalized = rawMode == null ? "" : rawMode.trim().toUpperCase(Locale.ROOT);
        if ("DATASET".equals(normalized) || "SEED_HASH".equals(normalized) || "EPHEMERAL".equals(normalized)) {
            return normalized;
        }
        return datasetKey == null || datasetKey.isBlank() ? "EPHEMERAL" : "DATASET";
    }

    private static String resolveDatasetKey(CrawlRequest request, CrawlMode crawlMode) {
        String provided = request.getDatasetKey() == null ? "" : request.getDatasetKey().trim();
        if (!provided.isBlank()) {
            return provided;
        }
        String datasetName = sanitizeStateSegment(request.getDatasetName());
        String profile = sanitizeStateSegment(request.getCrawlProfile());
        String target = sanitizeStateSegment(request.getTarget());
        String mode = crawlMode == null ? "discover" : crawlMode.name().toLowerCase(Locale.ROOT);
        if (!datasetName.isBlank() && !"default".equals(datasetName)) {
            return datasetName + ":" + profile + ":" + target + ":" + mode;
        }
        return "adhoc:" + seedFingerprint(request) + ":" + profile + ":" + target + ":" + mode;
    }

    private static String seedFingerprint(CrawlRequest request) {
        List<String> seeds = request == null || request.getSeeds() == null
                ? List.of()
                : request.getSeeds().stream()
                .map(CrawlService::normalizeForTokenMatch)
                .filter(value -> value != null && !value.isBlank())
                .sorted()
                .toList();
        String base = String.join("|", seeds);
        String hash = sha256(base);
        return hash.length() <= 12 ? hash : hash.substring(0, 12);
    }

    private static String sanitizeStateSegment(String raw) {
        String normalized = normalizeForTokenMatch(raw)
                .replaceAll("[^a-z0-9\\-_.]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+", "")
                .replaceAll("-+$", "");
        return normalized.isBlank() ? "default" : normalized;
    }

    private static VisitedUrlStore buildVisitedStore(CrawlRequest request) {
        if (!request.isPersistState()) {
            return new VisitedUrlStore();
        }
        Path stateDir = resolveStateDirPath(request.getStateDir());
        return new VisitedUrlStore(stateDir.resolve("visited-urls.txt"));
    }

    private static ContentHashStore buildContentHashStore(CrawlRequest request) {
        if (!request.isPersistState()) {
            return new ContentHashStore();
        }
        Path stateDir = resolveStateDirPath(request.getStateDir());
        return new ContentHashStore(stateDir.resolve("content-hashes.txt"));
    }

    private static Path resolveStateDirPath(String rawStateDir) {
        String normalized = rawStateDir == null ? "" : rawStateDir.trim();
        if (normalized.isBlank()) {
            return Paths.get(DEFAULT_STATE_ROOT, "ephemeral");
        }
        return Paths.get(normalized);
    }

    private static Set<String> normalizeTerms(List<String> terms) {
        Set<String> out = new HashSet<>();
        if (terms == null) {
            return out;
        }
        for (String term : terms) {
            if (term == null) {
                continue;
            }
            String normalized = normalizeForTokenMatch(term);
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static Set<String> normalizeSeeds(List<String> seeds, UrlCanonicalizer canonicalizer) {
        Set<String> out = new LinkedHashSet<>();
        if (seeds == null) {
            return out;
        }
        for (String seed : seeds) {
            String canonical = canonicalizer.canonicalize(seed);
            if (!canonical.isBlank()) {
                out.add(canonical);
            }
        }
        return out;
    }

    private static List<String> matchTerms(String text, Set<String> terms) {
        if (text == null || text.isBlank() || terms == null || terms.isEmpty()) {
            return List.of();
        }
        Set<String> textTokens = tokenize(normalizeForTokenMatch(text));
        if (textTokens.isEmpty()) {
            return List.of();
        }
        List<String> hits = new ArrayList<>();
        for (String term : terms) {
            Set<String> termTokens = tokenize(term);
            if (termTokens.isEmpty()) {
                continue;
            }
            int requiredMatches = Math.max(1, Math.min(TERM_MATCH_TOKEN_THRESHOLD, termTokens.size()));
            int tokenHits = 0;
            for (String token : termTokens) {
                if (textTokens.contains(token)) {
                    tokenHits++;
                    if (tokenHits >= requiredMatches) {
                        hits.add(term);
                        break;
                    }
                }
            }
        }
        return hits;
    }

    private static String normalizeForTokenMatch(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .trim();
        return normalized.replaceAll("\\s+", " ");
    }

    private static Set<String> tokenize(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String token : TOKEN_SPLIT_PATTERN.split(value)) {
            if (token == null || token.isBlank()) {
                continue;
            }
            if (token.length() >= 2) {
                out.add(token);
            }
        }
        if (out.isEmpty()) {
            String compact = value.trim();
            if (!compact.isBlank()) {
                out.add(compact);
            }
        }
        return out;
    }

    private static boolean isHostAllowed(String url, Set<String> allowedHosts, boolean sameHostOnly, UrlCanonicalizer canonicalizer) {
        if (!sameHostOnly) {
            return true;
        }
        String host = canonicalizer.hostOf(url);
        return !host.isBlank() && allowedHosts.contains(host);
    }

    private static Set<String> seedHosts(Set<String> seeds, UrlCanonicalizer canonicalizer) {
        Set<String> hosts = new HashSet<>();
        for (String seed : seeds) {
            String host = canonicalizer.hostOf(seed);
            if (!host.isBlank()) {
                hosts.add(host);
            }
        }
        return hosts;
    }

    private List<String> disallowedHosts(Set<String> seeds, UrlCanonicalizer canonicalizer) {
        if (seeds == null || seeds.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String seed : seeds) {
            String host = canonicalizer.hostOf(seed);
            if (!host.isBlank() && !sourceRegistryService.isHostAllowed(host)) {
                out.add(host);
            }
        }
        return new ArrayList<>(out);
    }

    private String buildZeroOutputError(Map<String, Long> stats, boolean productDetailMode) {
        long fetchedOk = stats == null ? 0L : stats.getOrDefault("fetchedOk", 0L);
        long skippedCompliance = stats == null ? 0L : stats.getOrDefault("skippedCompliance", 0L);
        long skippedRobots = stats == null ? 0L : stats.getOrDefault("skippedRobots", 0L);
        long skippedScope = stats == null ? 0L : stats.getOrDefault("skippedScope", 0L);
        long skippedLimits = stats == null ? 0L : stats.getOrDefault("skippedLimits", 0L);
        if (fetchedOk <= 0 && skippedCompliance > 0) {
            return "Run ended with zero output because all candidate URLs were blocked by source registry compliance.";
        }
        if (fetchedOk <= 0 && skippedRobots > 0) {
            return "Run ended with zero output because robots policy blocked all candidate URLs.";
        }
        if (fetchedOk <= 0 && (skippedScope > 0 || skippedLimits > 0)) {
            return "Run ended with zero output because scope or host limits filtered every candidate URL.";
        }
        if (productDetailMode) {
            return "Run ended with zero output because no viable product detail pages produced catalog rows.";
        }
        return "Run ended with zero output because no eligible content produced dataset chunks.";
    }

    private static String buildPriceText(com.fasterxml.jackson.databind.JsonNode priceNode) {
        if (priceNode == null || !priceNode.isObject()) {
            return "";
        }
        String value = priceNode.path("value").asText("").trim();
        String currency = priceNode.path("currency").asText("").trim();
        if (value.isBlank()) {
            return "";
        }
        return currency.isBlank() ? value : value + " " + currency;
    }

    private static String normalizeChunk(String chunk) {
        return chunk.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return input;
        }
    }

    private static String safeLogValue(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private void applySafeProdGuardrails(CrawlRequest request) {
        if (request == null || !safeProdGuardrailsEnabled) {
            return;
        }
        if (request.getMaxPages() <= 0 || request.getMaxPages() > safeProdMaxPages) {
            request.setMaxPages(safeProdMaxPages);
        }
        if (request.getMaxPagesPerHost() <= 0 || request.getMaxPagesPerHost() > safeProdMaxPagesPerHost) {
            request.setMaxPagesPerHost(safeProdMaxPagesPerHost);
        }
        if (request.getMaxBytesPerHost() <= 0L || request.getMaxBytesPerHost() > safeProdMaxBytesPerHost) {
            request.setMaxBytesPerHost(safeProdMaxBytesPerHost);
        }
        if (request.getMaxDepthPerHost() <= 0 || request.getMaxDepthPerHost() > safeProdMaxDepthPerHost) {
            request.setMaxDepthPerHost(safeProdMaxDepthPerHost);
        }
        if (request.getDelayMs() < safeProdMinDelayMs) {
            request.setDelayMs(safeProdMinDelayMs);
        }
        if (request.getMaxRetries() > safeProdMaxRetries) {
            request.setMaxRetries(safeProdMaxRetries);
        }
        if (safeProdMaxRuntimeSeconds > 0
                && (request.getMaxRuntimeSeconds() <= 0 || request.getMaxRuntimeSeconds() > safeProdMaxRuntimeSeconds)) {
            request.setMaxRuntimeSeconds(safeProdMaxRuntimeSeconds);
        }
        if (safeProdForceSameHostOnly && !request.isSameHostOnly()) {
            request.setSameHostOnly(true);
        }
        if (safeProdDisableRetryOnForbidden && request.isRetryOnForbidden()) {
            request.setRetryOnForbidden(false);
        }
    }

    private record SnapshotStatus(long lastSavedAtMs, long lastDequeued) {
    }

    private enum TerminalState {
        COMPLETED,
        FAILED,
        PAUSED,
        CANCELLED
    }
}
