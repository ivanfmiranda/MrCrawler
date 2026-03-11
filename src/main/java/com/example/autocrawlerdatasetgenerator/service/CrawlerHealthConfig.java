package com.example.autocrawlerdatasetgenerator.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

@Configuration
public class CrawlerHealthConfig {

    @Bean("crawlerDb")
    public HealthIndicator crawlerDbHealthIndicator(
            @Value("${crawler.metadata.enabled:false}") boolean metadataEnabled,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password
    ) {
        return () -> {
            if (!metadataEnabled) {
                return Health.up().withDetail("enabled", false).withDetail("reason", "metadata_disabled").build();
            }
            if (jdbcUrl == null || jdbcUrl.isBlank()) {
                return Health.down().withDetail("error", "crawler.metadata.jdbc-url is required").build();
            }
            try (Connection conn = DriverManager.getConnection(jdbcUrl, username, password);
                 PreparedStatement ps = conn.prepareStatement("select 1");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Health.up().withDetail("database", "postgres").build();
                }
                return Health.down().withDetail("error", "empty ping response").build();
            } catch (Exception e) {
                return Health.down(e).build();
            }
        };
    }

    @Bean("crawlerStorage")
    public HealthIndicator crawlerStorageHealthIndicator(
            @Value("${crawler.raw-storage.enabled:true}") boolean rawStorageEnabled,
            @Value("${crawler.raw-storage.dir:raw-pages}") String rawStorageDir,
            @Value("${crawler.export.dir:exports}") String exportDir,
            @Value("${normalization.artifact-store.enabled:true}") boolean normalizationArtifactEnabled,
            @Value("${normalization.artifact-store.dir:normalization-artifacts}") String normalizationArtifactDir
    ) {
        return () -> {
            try {
                Health.Builder builder = Health.up();
                if (rawStorageEnabled) {
                    checkWritableDir(Path.of(rawStorageDir), "raw-storage");
                    builder.withDetail("rawStorage", "ok");
                } else {
                    builder.withDetail("rawStorage", "disabled");
                }
                checkWritableDir(Path.of(exportDir), "export-storage");
                builder.withDetail("exportStorage", "ok");
                if (normalizationArtifactEnabled) {
                    checkWritableDir(Path.of(normalizationArtifactDir), "normalization-artifact-store");
                    builder.withDetail("normalizationArtifactStore", "ok");
                } else {
                    builder.withDetail("normalizationArtifactStore", "disabled");
                }
                return builder.build();
            } catch (Exception e) {
                return Health.down(e).build();
            }
        };
    }

    @Bean("crawlerExportWorker")
    public HealthIndicator crawlerExportWorkerHealthIndicator(DatasetExportService exportService) {
        return () -> {
            DatasetExportService.ExportWorkerHealth health = exportService.workerHealth();
            Health.Builder builder = health.running() ? Health.up() : Health.down();
            return builder
                    .withDetail("running", health.running())
                    .withDetail("poolSize", health.poolSize())
                    .withDetail("activeThreads", health.activeThreads())
                    .withDetail("queueSize", health.queueSize())
                    .withDetail("pendingJobs", health.pendingJobs())
                    .withDetail("failedJobs", health.failedJobs())
                    .withDetail("completedJobs", health.completedJobs())
                    .build();
        };
    }

    @Bean("crawlerJobQueueWorker")
    public HealthIndicator crawlerJobQueueWorkerHealthIndicator(JobQueueService jobQueueService) {
        return () -> {
            JobQueueService.QueueWorkerHealth health = jobQueueService.workerHealth();
            Health.Builder builder = health.workerEnabled() ? Health.up() : Health.unknown();
            return builder
                    .withDetail("apiEnabled", health.apiEnabled())
                    .withDetail("workerEnabled", health.workerEnabled())
                    .withDetail("workerId", health.workerId())
                    .withDetail("queued", health.queued())
                    .withDetail("running", health.running())
                    .withDetail("succeeded", health.succeeded())
                    .withDetail("failed", health.failed())
                    .withDetail("cancelled", health.cancelled())
                    .withDetail("deadLetter", health.deadLetter())
                    .build();
        };
    }

    private static void checkWritableDir(Path dir, String name) throws Exception {
        Files.createDirectories(dir);
        Path probe = dir.resolve(".healthcheck-" + name + ".tmp");
        Files.writeString(probe, "ok", StandardCharsets.UTF_8);
        Files.deleteIfExists(probe);
    }
}
