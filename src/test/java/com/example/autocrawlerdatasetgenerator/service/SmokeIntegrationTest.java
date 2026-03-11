package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers(disabledWithoutDocker = true)
class SmokeIntegrationTest {
    private static final AtomicInteger SEEDED_DATASETS = new AtomicInteger(0);
    private static final String TEST_ROOT = "target/it-smoke";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("crawler_smoke")
            .withUsername("crawler")
            .withPassword("crawler");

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

        registry.add("crawler.job-queue.enabled", () -> "false");
        registry.add("crawler.worker.role", () -> "api");
        registry.add("crawler.job-queue.poll-interval-ms", () -> "600000");
        registry.add("crawler.portal.enabled", () -> "false");

        registry.add("crawler.export.dir", () -> TEST_ROOT + "/exports");
        registry.add("crawler.raw-storage.enabled", () -> "false");
        registry.add("crawler.export.s3.enabled", () -> "false");

        registry.add("crawler.admin.datasets.source", () -> "db_only");
        registry.add("spring.task.scheduling.enabled", () -> "false");
    }

    @Autowired
    private CrawlMetadataService metadataService;

    @Autowired
    private DatasetExportService exportService;

    @MockBean
    private CrawlService crawlService;

    @Test
    void shouldBootstrapFlywayAndExportIdempotent() throws Exception {
        assertTrue(metadataService.isEnabled());
        Files.createDirectories(Path.of(TEST_ROOT));

        SeededDataset seeded = seedDatasetWithChunk("it-smoke");
        List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(seeded.datasetName());
        assertFalse(versions.isEmpty());
        DatasetVersionSummary latest = versions.get(0);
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

        DatasetExportJobResult completed = waitExportCompleted(requested.exportId(), Duration.ofSeconds(20));
        assertEquals("COMPLETED", completed.status(), completed.error());
        assertNotNull(completed.downloadUrl());
        assertFalse(completed.downloadUrl().isBlank());

        System.out.printf(
                "[it-metrics] test=SmokeIntegrationTest mode=db_only seededDatasets=%d dataset=%s version=%d exportStatus=%s%n",
                SEEDED_DATASETS.get(),
                seeded.datasetName(),
                seeded.datasetVersion(),
                completed.status()
        );
    }

    private SeededDataset seedDatasetWithChunk(String prefix) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String datasetName = prefix + "-" + suffix;
        String outputPath = TEST_ROOT + "/datasets/" + datasetName + ".jsonl";

        CrawlRequest request = new CrawlRequest();
        request.setTerms(List.of("snapdragon"));
        request.setSeeds(List.of("https://example.com"));
        request.setDatasetName(datasetName);
        request.setDatasetOwner("smoke@example.com");
        request.setOutputPath(outputPath);
        request.setStoreRawPages(false);
        request.setUseSitemaps(false);

        CrawlRunContext run = metadataService.startRun(request);
        String chunkSha = sha256(datasetName + "-chunk-" + run.datasetVersion());
        metadataService.recordChunk(
                run,
                "chunk-" + suffix,
                "https://example.com/p/" + suffix,
                "Smoke Phone " + suffix,
                "Snapdragon smoke chunk",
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
                "smoke seed chunk must exist before export"
        );
        int seededCount = SEEDED_DATASETS.incrementAndGet();
        System.out.printf(
                "[it-metrics] test=SmokeIntegrationTest mode=db_only seededDatasets=%d dataset=%s version=%d runId=%s%n",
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
            ps.setString(6, "Smoke Direct " + suffix);
            ps.setString(7, "Direct seeded smoke chunk");
            ps.setString(8, "[\"snapdragon\"]");
            ps.setString(9, chunkSha);
            ps.setTimestamp(10, Timestamp.from(Instant.now()));
            ps.executeUpdate();
        }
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

    private record SeededDataset(
            String datasetName,
            int datasetVersion,
            String runId,
            String outputPath
    ) {
    }
}
