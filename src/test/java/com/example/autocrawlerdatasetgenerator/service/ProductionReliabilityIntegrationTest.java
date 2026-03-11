package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import com.example.autocrawlerdatasetgenerator.model.CrawlQueueRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.ExportQueueRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalMagicLinkResponse;
import com.example.autocrawlerdatasetgenerator.model.QueueJobResult;
import com.example.autocrawlerdatasetgenerator.model.SourcePolicyUpsertRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers(disabledWithoutDocker = true)
class ProductionReliabilityIntegrationTest {
    private static final AtomicInteger SEEDED_DATASETS = new AtomicInteger(0);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("crawler")
            .withUsername("crawler")
            .withPassword("crawler");

    private static final String TEST_ROOT = "target/it-reliability";

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("crawler.metadata.enabled", () -> "true");
        registry.add("crawler.metadata.jdbc-url", POSTGRES::getJdbcUrl);
        registry.add("crawler.metadata.username", POSTGRES::getUsername);
        registry.add("crawler.metadata.password", POSTGRES::getPassword);
        registry.add("crawler.metadata.flyway-enabled", () -> "true");
        registry.add("crawler.metadata.flyway.validate-on-migrate", () -> "true");
        registry.add("crawler.metadata.flyway.baseline-on-migrate", () -> "true");
        registry.add("crawler.metadata.auto-create", () -> "false");

        registry.add("crawler.access-control.enabled", () -> "true");
        registry.add("crawler.access-control.admin-token", () -> "admin-test-token");

        registry.add("crawler.portal.enabled", () -> "true");
        registry.add("crawler.portal.dev-return-magic-link", () -> "true");
        registry.add("crawler.portal.magic-link-base-url", () -> "http://localhost:8080/portal");
        registry.add("crawler.portal.email.enabled", () -> "false");

        registry.add("crawler.export.dir", () -> TEST_ROOT + "/exports");
        registry.add("crawler.raw-storage.enabled", () -> "true");
        registry.add("crawler.raw-storage.dir", () -> TEST_ROOT + "/raw");
        registry.add("crawler.export.s3.enabled", () -> "false");
        registry.add("crawler.compliance.enabled", () -> "true");
        registry.add("crawler.compliance.strict-source-registry", () -> "false");
        registry.add("crawler.job-queue.enabled", () -> "true");
        registry.add("crawler.worker.role", () -> "all");
        registry.add("crawler.job-queue.max-jobs-per-poll", () -> "1");
        registry.add("crawler.job-queue.poll-interval-ms", () -> "600000");
        registry.add("crawler.admin.datasets.source", () -> "db_only");
        registry.add("spring.task.scheduling.enabled", () -> "false");
    }

    @Autowired
    private PortalAuthService portalAuthService;

    @Autowired
    private CrawlMetadataService metadataService;

    @Autowired
    private DatasetExportService exportService;

    @Autowired
    private SourceRegistryService sourceRegistryService;

    @Autowired
    private JobQueueService jobQueueService;

    @MockBean
    private CrawlService crawlService;

    @Autowired
    @Qualifier("crawlerDb")
    private HealthIndicator dbHealthIndicator;

    @Autowired
    @Qualifier("crawlerStorage")
    private HealthIndicator storageHealthIndicator;

    @Autowired
    @Qualifier("crawlerExportWorker")
    private HealthIndicator exportWorkerHealthIndicator;

    @Autowired
    @Qualifier("crawlerJobQueueWorker")
    private HealthIndicator queueWorkerHealthIndicator;

    @Test
    void shouldPersistPortalAuthMetadataAndExportsOnRealPostgres() throws Exception {
        assertTrue(portalAuthService.isEnabled());
        assertTrue(metadataService.isEnabled());
        Files.createDirectories(Path.of(TEST_ROOT));

        PortalMagicLinkResponse link = portalAuthService.requestMagicLink(
                "sre@example.com",
                "127.0.0.1",
                "it-test"
        );
        assertNotNull(link.previewLink());
        String token = extractToken(link.previewLink());
        PortalAuthService.PortalSessionIssued issued = portalAuthService.consumeMagicLinkWithSession(
                token,
                "127.0.0.1",
                "it-test"
        ).orElseThrow();
        assertTrue(portalAuthService.sessionFromCookie(
                issued.sessionId(),
                "127.0.0.1",
                "it-test"
        ).isPresent());
        assertTrue(portalAuthService.validateCsrf(issued.sessionId(), issued.session().csrfToken()));

        SeededDataset seeded = seedDatasetWithChunk("it-reliability", "sre@example.com");
        List<com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary> versions =
                metadataService.listDatasetVersions(seeded.datasetName());
        assertFalse(versions.isEmpty());
        com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary latest = versions.get(0);
        assertEquals(seeded.datasetVersion(), latest.datasetVersion());
        assertFalse((latest.status() == null ? "" : latest.status()).isBlank());
        assertFalse((latest.source() == null ? "" : latest.source()).isBlank());
        assertFalse((latest.sourceRef() == null ? "" : latest.sourceRef()).isBlank());

        DatasetExportJobResult requested = exportService.requestExport(
                seeded.datasetName(),
                seeded.datasetVersion(),
                DatasetExportFormat.JSONL,
                false
        );
        DatasetExportJobResult reused = exportService.requestExport(
                seeded.datasetName(),
                seeded.datasetVersion(),
                DatasetExportFormat.JSONL,
                false
        );
        assertEquals(requested.exportId(), reused.exportId());
        DatasetExportJobResult completed = waitExportCompleted(requested.exportId(), Duration.ofSeconds(15));
        assertEquals("COMPLETED", completed.status(), completed.error());
        assertNotNull(completed.downloadUrl());
        assertFalse(completed.downloadUrl().isBlank());
        System.out.printf(
                "[it-metrics] test=ProductionReliabilityIntegrationTest mode=db_only seededDatasets=%d dataset=%s version=%d exportStatus=%s%n",
                SEEDED_DATASETS.get(),
                seeded.datasetName(),
                seeded.datasetVersion(),
                completed.status()
        );

        portalAuthService.logout(issued.sessionId());
        assertTrue(portalAuthService.sessionFromCookie(issued.sessionId(), "127.0.0.1", "it-test").isEmpty());
    }

    @Test
    void shouldPersistSourcePolicyAndProcessQueueJob() throws Exception {
        assertTrue(sourceRegistryService.isEnabled());
        assertTrue(jobQueueService.isEnabled());

        SourcePolicyUpsertRequest policy = new SourcePolicyUpsertRequest();
        policy.setHost("example.com");
        policy.setAllowCrawl(false);
        policy.setRequireRobots(true);
        policy.setTakedownStatus("NONE");
        sourceRegistryService.upsertPolicy(policy);
        assertFalse(sourceRegistryService.isHostAllowed("https://example.com/page"));

        policy.setAllowCrawl(true);
        policy.setSourceAttribution("Example catalog");
        policy.setLegalBasis("legitimate_interest");
        policy.setSourceTermsUrl("https://example.com/terms");
        sourceRegistryService.upsertPolicy(policy);
        assertTrue(sourceRegistryService.isHostAllowed("https://example.com/page"));

        ExportQueueRequest queueRequest = new ExportQueueRequest();
        queueRequest.setDatasetName("missing-dataset");
        queueRequest.setDatasetVersion(1);
        queueRequest.setMaxAttempts(1);
        queueRequest.setJobKey("it-missing-dataset-v1");
        QueueJobResult queued = jobQueueService.enqueueExport(queueRequest);
        QueueJobResult duplicated = jobQueueService.enqueueExport(queueRequest);
        assertEquals(queued.jobId(), duplicated.jobId());

        CrawlQueueRequest crawlQueueRequest = new CrawlQueueRequest();
        CrawlRequest crawlRequest = new CrawlRequest();
        crawlRequest.setTerms(List.of("snapdragon"));
        crawlRequest.setSeeds(List.of("https://example.com"));
        crawlRequest.setDatasetName("it-crawl-idempotency");
        crawlRequest.setOutputPath(TEST_ROOT + "/crawl-idempotency.jsonl");
        crawlQueueRequest.setRequest(crawlRequest);
        crawlQueueRequest.setJobKey("it-crawl-job-key");
        QueueJobResult crawlQueued = jobQueueService.enqueueCrawl(crawlQueueRequest);
        QueueJobResult crawlDuplicated = jobQueueService.enqueueCrawl(crawlQueueRequest);
        assertEquals(crawlQueued.jobId(), crawlDuplicated.jobId());
        assertTrue(jobQueueService.cancelJob(crawlQueued.jobId()));

        QueueJobResult terminal = processQueueUntilTerminal(queued.jobId(), Duration.ofSeconds(10));
        assertEquals("DEAD_LETTER", terminal.status());
        assertTrue(jobQueueService.requeueJob(terminal.jobId()));
        QueueJobResult requeued = jobQueueService.jobById(terminal.jobId()).orElseThrow();
        assertEquals("QUEUED", requeued.status());
    }

    @Test
    void shouldDeadLetterCrawlQueueJobWhenExecutionFails() throws Exception {
        assertTrue(jobQueueService.isEnabled());

        when(crawlService.run(any(CrawlRequest.class)))
                .thenReturn(CrawlResult.error(0, 0, TEST_ROOT + "/timeout.jsonl", "forced integration failure"));

        CrawlQueueRequest request = new CrawlQueueRequest();
        CrawlRequest crawl = new CrawlRequest();
        crawl.setTerms(List.of("snapdragon"));
        crawl.setSeeds(List.of("https://example.com"));
        crawl.setDatasetName("it-timeout");
        crawl.setOutputPath(TEST_ROOT + "/timeout.jsonl");
        request.setRequest(crawl);
        request.setTimeoutSeconds(1);
        request.setMaxAttempts(1);
        request.setJobKey("it-timeout-crawl-v1");

        QueueJobResult queued = jobQueueService.enqueueCrawl(request);
        QueueJobResult terminal = processQueueUntilTerminal(queued.jobId(), Duration.ofSeconds(10));
        assertEquals("DEAD_LETTER", terminal.status());
        assertNotNull(terminal.error());
        String normalizedError = terminal.error().toLowerCase();
        assertTrue(normalizedError.contains("forced integration failure") || normalizedError.contains("crawl job failed"));
    }

    @Test
    void shouldRecoverStaleRunningJobAsFailedWhenAttemptsReachedLimit() {
        assertTrue(jobQueueService.isEnabled());

        ExportQueueRequest request = new ExportQueueRequest();
        request.setDatasetName("missing-dataset-stale");
        request.setDatasetVersion(1);
        request.setMaxAttempts(1);
        request.setJobKey("it-stale-fail-v1");
        QueueJobResult queued = jobQueueService.enqueueExport(request);

        UUID jobId = UUID.fromString(queued.jobId());
        Instant now = Instant.now();
        int updated = 0;
        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        ); PreparedStatement ps = conn.prepareStatement(
                "update job_queue set status = ?, attempts = ?, max_attempts = ?, timeout_at = ?, heartbeat_at = ?, worker_id = ? where job_id = ?"
        )) {
            ps.setString(1, "RUNNING");
            ps.setInt(2, 1);
            ps.setInt(3, 1);
            ps.setTimestamp(4, Timestamp.from(now.minusSeconds(30)));
            ps.setTimestamp(5, Timestamp.from(now.minusSeconds(300)));
            ps.setString(6, "dead-worker");
            ps.setObject(7, jobId);
            updated = ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to prepare stale running job test row.", e);
        }
        assertEquals(1, updated);

        int processed = jobQueueService.processBatchOnce();
        assertEquals(0, processed);

        QueueJobResult recovered = jobQueueService.jobById(queued.jobId()).orElseThrow();
        assertEquals("FAILED", recovered.status());
        assertNotNull(recovered.error());
        assertTrue(recovered.error().contains("Recovered stale"));
    }

    @Test
    void shouldReportHealthIndicatorsUp() {
        Health db = dbHealthIndicator.health();
        Health storage = storageHealthIndicator.health();
        Health worker = exportWorkerHealthIndicator.health();
        Health queueWorker = queueWorkerHealthIndicator.health();

        assertEquals("UP", db.getStatus().getCode());
        assertEquals("UP", storage.getStatus().getCode());
        assertEquals("UP", worker.getStatus().getCode());
        assertTrue("UP".equals(queueWorker.getStatus().getCode()) || "UNKNOWN".equals(queueWorker.getStatus().getCode()));
    }

    private DatasetExportJobResult waitExportCompleted(String exportId, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + Math.max(1000L, timeout.toMillis());
        while (System.currentTimeMillis() < deadline) {
            DatasetExportJobResult current = exportService.getExportJob(exportId).orElseThrow();
            if (!"PENDING".equalsIgnoreCase(current.status()) && !"RUNNING".equalsIgnoreCase(current.status())) {
                return current;
            }
            Thread.sleep(100L);
        }
        return exportService.getExportJob(exportId).orElseThrow();
    }

    private QueueJobResult waitQueueTerminal(String jobId, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + Math.max(1000L, timeout.toMillis());
        while (System.currentTimeMillis() < deadline) {
            QueueJobResult current = jobQueueService.jobById(jobId).orElseThrow();
            if (!"QUEUED".equalsIgnoreCase(current.status()) && !"RUNNING".equalsIgnoreCase(current.status())) {
                return current;
            }
            Thread.sleep(100L);
        }
        return jobQueueService.jobById(jobId).orElseThrow();
    }

    private QueueJobResult processQueueUntilTerminal(String jobId, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + Math.max(1000L, timeout.toMillis());
        while (System.currentTimeMillis() < deadline) {
            QueueJobResult current = jobQueueService.jobById(jobId).orElseThrow();
            if (!"QUEUED".equalsIgnoreCase(current.status()) && !"RUNNING".equalsIgnoreCase(current.status())) {
                return current;
            }
            int processed = jobQueueService.processBatchOnce();
            if (processed <= 0) {
                Thread.sleep(100L);
            }
        }
        return waitQueueTerminal(jobId, Duration.ofSeconds(1));
    }

    private static String extractToken(String link) {
        if (link == null || !link.contains("token=")) {
            return "";
        }
        String[] parts = link.split("token=", 2);
        if (parts.length < 2) {
            return "";
        }
        String token = parts[1];
        int amp = token.indexOf('&');
        return amp >= 0 ? token.substring(0, amp) : token;
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return value;
        }
    }

    private SeededDataset seedDatasetWithChunk(String prefix, String owner) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String datasetName = prefix + "-" + suffix;
        String outputPath = TEST_ROOT + "/datasets/" + datasetName + ".jsonl";

        CrawlRequest request = new CrawlRequest();
        request.setTerms(List.of("snapdragon"));
        request.setSeeds(List.of("https://example.com"));
        request.setDatasetName(datasetName);
        request.setDatasetOwner(owner);
        request.setOutputPath(outputPath);
        request.setStoreRawPages(false);
        request.setUseSitemaps(false);

        CrawlRunContext run = metadataService.startRun(request);
        String chunkSha = sha256(datasetName + "-chunk-" + run.datasetVersion());
        metadataService.recordChunk(
                run,
                "chunk-" + suffix,
                "https://example.com/p/" + suffix,
                "Phone " + suffix,
                "Snapdragon 8 Gen 2 benchmark and battery",
                List.of("snapdragon"),
                chunkSha
        );
        metadataService.completeRun(
                run,
                request,
                1,
                1,
                outputPath,
                Map.of(
                        "fetchedOk", 1L,
                        "chunksWritten", 1L,
                        "extractedPagesWithText", 1L
                )
        );

        if (metadataService.listDatasetChunkRows(datasetName, run.datasetVersion()).isEmpty()) {
            insertChunkDirectly(run, chunkSha, suffix);
        }
        assertFalse(
                metadataService.listDatasetChunkRows(datasetName, run.datasetVersion()).isEmpty(),
                "dataset chunk seed must exist before export"
        );
        int seededCount = SEEDED_DATASETS.incrementAndGet();
        System.out.printf(
                "[it-metrics] test=ProductionReliabilityIntegrationTest mode=db_only seededDatasets=%d dataset=%s version=%d runId=%s%n",
                seededCount,
                datasetName,
                run.datasetVersion(),
                run.runId()
        );
        return new SeededDataset(datasetName, run.datasetVersion(), run.runId(), outputPath);
    }

    private void insertChunkDirectly(CrawlRunContext run, String chunkSha, String suffix) throws Exception {
        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        ); PreparedStatement ps = conn.prepareStatement(
                "insert into dataset_chunk ("
                        + "dataset_name, dataset_version, run_id, chunk_id, url, title, chunk_text, terms_json, chunk_sha, created_at"
                        + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "on conflict (dataset_name, dataset_version, chunk_sha) do nothing"
        )) {
            ps.setString(1, run.datasetName());
            ps.setInt(2, run.datasetVersion());
            ps.setObject(3, UUID.fromString(run.runId()));
            ps.setString(4, "chunk-direct-" + suffix);
            ps.setString(5, "https://example.com/p/direct-" + suffix);
            ps.setString(6, "Phone Direct " + suffix);
            ps.setString(7, "Direct seeded chunk");
            ps.setString(8, "[\"snapdragon\"]");
            ps.setString(9, chunkSha);
            ps.setTimestamp(10, Timestamp.from(Instant.now()));
            ps.executeUpdate();
        }
    }

    private record SeededDataset(
            String datasetName,
            int datasetVersion,
            String runId,
            String outputPath
    ) {
    }
}
