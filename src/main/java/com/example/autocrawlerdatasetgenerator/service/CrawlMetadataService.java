package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlPageRecord;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunEvent;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunContext;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetChangeSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetChangedPage;
import com.example.autocrawlerdatasetgenerator.model.DatasetChunkSearchHit;
import com.example.autocrawlerdatasetgenerator.model.DatasetChunkExportRow;
import com.example.autocrawlerdatasetgenerator.model.DatasetPageSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import com.example.autocrawlerdatasetgenerator.model.RunChunkSample;
import com.example.autocrawlerdatasetgenerator.model.RunFailureSample;
import com.example.autocrawlerdatasetgenerator.core.ContentHashStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class CrawlMetadataService {
    private final boolean enabled;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean flywayEnabled;
    private final boolean flywayValidateOnMigrate;
    private final boolean flywayBaselineOnMigrate;
    private final boolean autoCreate;
    private final boolean recordPages;
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicBoolean schemaReady = new AtomicBoolean(false);
    private final Map<String, AtomicInteger> localVersionCounters = new ConcurrentHashMap<>();

    public CrawlMetadataService(
            @Value("${crawler.metadata.enabled:false}") boolean enabled,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password,
            @Value("${crawler.metadata.flyway-enabled:true}") boolean flywayEnabled,
            @Value("${crawler.metadata.flyway.validate-on-migrate:true}") boolean flywayValidateOnMigrate,
            @Value("${crawler.metadata.flyway.baseline-on-migrate:true}") boolean flywayBaselineOnMigrate,
            @Value("${crawler.metadata.auto-create:${crawler.metadata.auto-create-tables:false}}") boolean autoCreate,
            @Value("${crawler.metadata.record-pages:true}") boolean recordPages
    ) {
        this.enabled = enabled;
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;
        this.flywayEnabled = flywayEnabled;
        this.flywayValidateOnMigrate = flywayValidateOnMigrate;
        this.flywayBaselineOnMigrate = flywayBaselineOnMigrate;
        this.autoCreate = autoCreate;
        this.recordPages = recordPages;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public DatasetRegistryAvailability datasetRegistryAvailability() {
        if (!enabled) {
            return new DatasetRegistryAvailability(false, false, 0L, "metadata_disabled");
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement("select count(*) from dataset");
                 ResultSet rs = ps.executeQuery()) {
                long totalDatasets = rs.next() ? Math.max(0L, rs.getLong(1)) : 0L;
                return new DatasetRegistryAvailability(true, true, totalDatasets, "");
            }
        } catch (Exception e) {
            return new DatasetRegistryAvailability(
                    true,
                    false,
                    0L,
                    e.getClass().getSimpleName().toLowerCase(Locale.ROOT)
            );
        }
    }

    public CrawlRunContext startRun(CrawlRequest request) {
        String runId = UUID.randomUUID().toString();
        String datasetName = resolveDatasetName(request);
        if (!enabled) {
            int localVersion = localVersionCounters
                    .computeIfAbsent(datasetName, key -> new AtomicInteger(0))
                    .incrementAndGet();
            return new CrawlRunContext(runId, datasetName, localVersion, false);
        }
        validateConfiguration();

        try (Connection conn = openConnection()) {
            conn.setAutoCommit(false);
            ensureSchema(conn);

            int datasetVersion = nextDatasetVersion(conn, datasetName);
            String requestJson = mapper.writeValueAsString(request);

            String sql = "insert into crawl_run "
                    + "(run_id, dataset_name, dataset_version, request_json, status, started_at, output_path) "
                    + "values (?, ?, ?, ?, ?, ?, ?)";
            UUID runUuid = UUID.fromString(runId);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                ps.setString(2, datasetName);
                ps.setInt(3, datasetVersion);
                ps.setString(4, requestJson);
                ps.setString(5, "RUNNING");
                ps.setTimestamp(6, Timestamp.from(Instant.now()));
                ps.setString(7, request.getOutputPath());
                ps.executeUpdate();
            }
            insertRunEvent(conn, runUuid, "INFO", "RUN_STARTED", "Run started.", requestJson);
            conn.commit();
            return new CrawlRunContext(runId, datasetName, datasetVersion, true);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to persist crawl run metadata: " + e.getMessage(), e);
        }
    }

    public CrawlRunContext queueRun(CrawlRequest request) {
        String runId = UUID.randomUUID().toString();
        String datasetName = resolveDatasetName(request);
        if (!enabled) {
            int localVersion = localVersionCounters
                    .computeIfAbsent(datasetName, key -> new AtomicInteger(0))
                    .incrementAndGet();
            return new CrawlRunContext(runId, datasetName, localVersion, false);
        }
        validateConfiguration();

        try (Connection conn = openConnection()) {
            conn.setAutoCommit(false);
            ensureSchema(conn);

            int datasetVersion = nextDatasetVersion(conn, datasetName);
            String requestJson = mapper.writeValueAsString(request);

            String sql = "insert into crawl_run "
                    + "(run_id, dataset_name, dataset_version, request_json, status, started_at, output_path) "
                    + "values (?, ?, ?, ?, ?, ?, ?)";
            UUID runUuid = UUID.fromString(runId);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                ps.setString(2, datasetName);
                ps.setInt(3, datasetVersion);
                ps.setString(4, requestJson);
                ps.setString(5, "QUEUED");
                ps.setTimestamp(6, Timestamp.from(Instant.now()));
                ps.setString(7, request == null ? "" : request.getOutputPath());
                ps.executeUpdate();
            }
            insertRunEvent(conn, runUuid, "INFO", "RUN_QUEUED", "Run queued.", requestJson);
            conn.commit();
            return new CrawlRunContext(runId, datasetName, datasetVersion, true);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to queue crawl run metadata: " + e.getMessage(), e);
        }
    }

    public CrawlRunContext startRun(CrawlRequest request, CrawlRunContext queuedRunContext) {
        if (queuedRunContext == null || queuedRunContext.runId() == null || queuedRunContext.runId().isBlank()) {
            return startRun(request);
        }
        if (!enabled || !queuedRunContext.persistedInMetadata()) {
            return queuedRunContext;
        }
        validateConfiguration();

        UUID runUuid = UUID.fromString(queuedRunContext.runId());
        try (Connection conn = openConnection()) {
            conn.setAutoCommit(false);
            ensureSchema(conn);
            String requestJson = mapper.writeValueAsString(request);
            String sql = "update crawl_run set request_json = ?, status = ?, started_at = ?, output_path = ?, error = null "
                    + "where run_id = ?";
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, requestJson);
                ps.setString(2, "RUNNING");
                ps.setTimestamp(3, Timestamp.from(Instant.now()));
                ps.setString(4, request == null ? "" : request.getOutputPath());
                ps.setObject(5, runUuid);
                updated = ps.executeUpdate();
            }
            if (updated <= 0) {
                conn.rollback();
                throw new IllegalStateException("Queued run not found in metadata.");
            }
            insertRunEvent(conn, runUuid, "INFO", "RUN_STARTED", "Run started.", requestJson);
            conn.commit();
            return queuedRunContext;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to start queued crawl run metadata: " + e.getMessage(), e);
        }
    }

    public void recordPage(CrawlRunContext runContext, CrawlPageRecord pageRecord) {
        if (!enabled || !recordPages || runContext == null || !runContext.persistedInMetadata() || pageRecord == null) {
            return;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "insert into crawl_page "
                    + "(run_id, url, fetch_status, fetch_ok, latency_ms, response_bytes, raw_path, text_chars, "
                    + "content_hash, chunks_written, quality_score, reason_skipped, original_bytes_sha, "
                    + "decoded_text_sha, detected_charset, decode_fallback_used, recorded_at) "
                    + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, UUID.fromString(runContext.runId()));
                ps.setString(2, pageRecord.url());
                ps.setInt(3, pageRecord.fetchStatus());
                ps.setBoolean(4, pageRecord.fetchOk());
                ps.setLong(5, Math.max(0L, pageRecord.latencyMs()));
                if (pageRecord.responseBytes() == null) {
                    ps.setNull(6, java.sql.Types.BIGINT);
                } else {
                    ps.setLong(6, Math.max(0L, pageRecord.responseBytes()));
                }
                ps.setString(7, pageRecord.rawPath());
                if (pageRecord.textChars() == null) {
                    ps.setNull(8, java.sql.Types.INTEGER);
                } else {
                    ps.setInt(8, pageRecord.textChars());
                }
                ps.setString(9, pageRecord.contentHash());
                ps.setInt(10, Math.max(0, pageRecord.chunksWritten()));
                if (pageRecord.qualityScore() == null) {
                    ps.setNull(11, java.sql.Types.DOUBLE);
                } else {
                    ps.setDouble(11, pageRecord.qualityScore());
                }
                ps.setString(12, pageRecord.reasonSkipped());
                ps.setString(13, pageRecord.originalBytesSha());
                ps.setString(14, pageRecord.decodedTextSha());
                ps.setString(15, pageRecord.detectedCharset());
                if (pageRecord.decodeFallbackUsed() == null) {
                    ps.setNull(16, java.sql.Types.BOOLEAN);
                } else {
                    ps.setBoolean(16, pageRecord.decodeFallbackUsed());
                }
                ps.setTimestamp(17, Timestamp.from(pageRecord.recordedAt() == null ? Instant.now() : pageRecord.recordedAt()));
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
    }

    public void recordChunk(
            CrawlRunContext runContext,
            String chunkId,
            String url,
            String title,
            String chunkText,
            List<String> terms,
            String chunkSha
    ) {
        if (!enabled || runContext == null || !runContext.persistedInMetadata()) {
            return;
        }
        if (chunkText == null || chunkText.isBlank() || chunkSha == null || chunkSha.isBlank()) {
            return;
        }

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "insert into dataset_chunk ("
                    + "dataset_name, dataset_version, run_id, chunk_id, url, title, chunk_text, terms_json, chunk_sha, created_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (dataset_name, dataset_version, chunk_sha) do nothing";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, sanitizeDatasetName(runContext.datasetName()));
                ps.setInt(2, runContext.datasetVersion());
                ps.setObject(3, UUID.fromString(runContext.runId()));
                ps.setString(4, chunkId == null || chunkId.isBlank() ? UUID.randomUUID().toString() : chunkId);
                ps.setString(5, url);
                ps.setString(6, title);
                ps.setString(7, chunkText);
                ps.setString(8, mapper.writeValueAsString(terms == null ? List.of() : terms));
                ps.setString(9, chunkSha);
                ps.setTimestamp(10, Timestamp.from(Instant.now()));
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
    }

    public int seedContentHashesFromLatestVersion(
            String datasetName,
            int limit,
            ContentHashStore contentHashStore
    ) {
        if (!enabled || datasetName == null || datasetName.isBlank() || contentHashStore == null) {
            return 0;
        }
        int safeLimit = Math.max(1, Math.min(500_000, limit));
        String normalizedDataset = sanitizeDatasetName(datasetName);
        int version = latestPublishedDatasetVersion(normalizedDataset)
                .or(() -> latestDatasetVersion(normalizedDataset))
                .orElse(0);
        if (version <= 0) {
            return 0;
        }

        int seeded = 0;
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select cp.content_hash "
                    + "from crawl_page cp "
                    + "join crawl_run cr on cr.run_id = cp.run_id "
                    + "where cr.dataset_name = ? and cr.dataset_version = ? and cp.content_hash is not null and cp.content_hash <> '' "
                    + "order by cp.id desc limit ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedDataset);
                ps.setInt(2, version);
                ps.setInt(3, safeLimit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String contentHash = normalizeOptional(rs.getString("content_hash"));
                        if (contentHash != null && contentHashStore.markHashIfNew(contentHash)) {
                            seeded++;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            return 0;
        }
        return seeded;
    }

    public void completeRun(
            CrawlRunContext runContext,
            CrawlRequest request,
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            Map<String, Long> stats
    ) {
        updateRun(runContext, "COMPLETED", pagesFetched, chunksWritten, outputPath, null, stats);
        upsertDatasetRegistry(runContext, request, outputPath, pagesFetched, chunksWritten, stats);
    }

    public void failRun(
            CrawlRunContext runContext,
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            String error,
            Map<String, Long> stats
    ) {
        updateRun(runContext, "FAILED", pagesFetched, chunksWritten, outputPath, error, stats);
    }

    public void pauseRun(
            CrawlRunContext runContext,
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            Map<String, Long> stats
    ) {
        updateRun(runContext, "PAUSED", pagesFetched, chunksWritten, outputPath, "Paused by user request", stats);
    }

    public void cancelRun(
            CrawlRunContext runContext,
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            Map<String, Long> stats
    ) {
        updateRun(runContext, "CANCELLED", pagesFetched, chunksWritten, outputPath, "Cancelled by user request", stats);
    }

    public boolean markPauseRequested(String runId) {
        return updateRunRequestedAt(runId, "pause_requested_at");
    }

    public boolean markCancelRequested(String runId) {
        return updateRunRequestedAt(runId, "cancel_requested_at");
    }

    public Optional<CrawlRequest> loadRequestForRun(String runId) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select request_json from crawl_run where run_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    String requestJson = rs.getString("request_json");
                    if (requestJson == null || requestJson.isBlank()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapper.readValue(requestJson, CrawlRequest.class));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Map<String, Long> runStats(String runId) {
        if (!enabled) {
            return Map.of();
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return Map.of();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select stats_json from crawl_run where run_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Map.of();
                    }
                    String statsJson = rs.getString("stats_json");
                    if (statsJson == null || statsJson.isBlank()) {
                        return Map.of();
                    }
                    Map<String, Long> out = new LinkedHashMap<>();
                    mapper.readTree(statsJson).fields().forEachRemaining(entry -> {
                        if (entry.getValue() != null && entry.getValue().canConvertToLong()) {
                            out.put(entry.getKey(), entry.getValue().asLong());
                        }
                    });
                    return out;
                }
            }
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    public Optional<RunControlStatus> getRunControlStatus(String runId) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select status, pause_requested_at, cancel_requested_at, stopped_at, started_at, finished_at "
                    + "from crawl_run where run_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new RunControlStatus(
                            runId,
                            rs.getString("status"),
                            toInstant(rs.getTimestamp("pause_requested_at")),
                            toInstant(rs.getTimestamp("cancel_requested_at")),
                            toInstant(rs.getTimestamp("stopped_at")),
                            toInstant(rs.getTimestamp("started_at")),
                            toInstant(rs.getTimestamp("finished_at"))
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public List<CrawlRunSummary> listRuns(String datasetName, String status, int limit) {
        if (!enabled) {
            return List.of();
        }
        String normalizedDataset = normalizeOptional(datasetName);
        String normalizedStatus = normalizeOptional(status);
        int safeLimit = Math.max(1, Math.min(1000, limit));
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            StringBuilder sql = new StringBuilder("select run_id, dataset_name, dataset_version, status, pages_fetched, chunks_written, ")
                    .append("output_path, error, started_at, finished_at, pause_requested_at, cancel_requested_at, stopped_at ")
                    .append("from crawl_run where 1=1 ");
            List<Object> params = new ArrayList<>();
            if (normalizedDataset != null) {
                sql.append("and dataset_name = ? ");
                params.add(sanitizeDatasetName(normalizedDataset));
            }
            if (normalizedStatus != null) {
                sql.append("and status = ? ");
                params.add(normalizedStatus.toUpperCase(Locale.ROOT));
            }
            sql.append("order by started_at desc nulls last, run_id desc limit ?");
            params.add(safeLimit);

            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                for (int i = 0; i < params.size(); i++) {
                    ps.setObject(i + 1, params.get(i));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    List<CrawlRunSummary> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new CrawlRunSummary(
                                toStringSafe(rs.getObject("run_id")),
                                rs.getString("dataset_name"),
                                rs.getInt("dataset_version"),
                                rs.getString("status"),
                                rs.getInt("pages_fetched"),
                                rs.getInt("chunks_written"),
                                rs.getString("output_path"),
                                rs.getString("error"),
                                toIso(rs.getTimestamp("started_at")),
                                toIso(rs.getTimestamp("finished_at")),
                                toIso(rs.getTimestamp("pause_requested_at")),
                                toIso(rs.getTimestamp("cancel_requested_at")),
                                toIso(rs.getTimestamp("stopped_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public Optional<CrawlRunSummary> runById(String runId) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select run_id, dataset_name, dataset_version, status, pages_fetched, chunks_written, "
                    + "output_path, error, started_at, finished_at, pause_requested_at, cancel_requested_at, stopped_at "
                    + "from crawl_run where run_id = ? limit 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new CrawlRunSummary(
                            toStringSafe(rs.getObject("run_id")),
                            rs.getString("dataset_name"),
                            rs.getInt("dataset_version"),
                            rs.getString("status"),
                            rs.getInt("pages_fetched"),
                            rs.getInt("chunks_written"),
                            rs.getString("output_path"),
                            rs.getString("error"),
                            toIso(rs.getTimestamp("started_at")),
                            toIso(rs.getTimestamp("finished_at")),
                            toIso(rs.getTimestamp("pause_requested_at")),
                            toIso(rs.getTimestamp("cancel_requested_at")),
                            toIso(rs.getTimestamp("stopped_at"))
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public List<RunFailureSample> listRunFailures(String runId, int limit) {
        if (!enabled) {
            return List.of();
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(500, limit));
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select run_id, url, fetch_status, fetch_ok, latency_ms, response_bytes, reason_skipped, recorded_at "
                    + "from crawl_page where run_id = ? and (fetch_ok = false or reason_skipped is not null) "
                    + "order by id desc limit ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                ps.setInt(2, safeLimit);
                try (ResultSet rs = ps.executeQuery()) {
                    List<RunFailureSample> out = new ArrayList<>();
                    while (rs.next()) {
                        long responseBytes = rs.getLong("response_bytes");
                        Long bytes = rs.wasNull() ? null : Math.max(0L, responseBytes);
                        out.add(new RunFailureSample(
                                toStringSafe(rs.getObject("run_id")),
                                rs.getString("url"),
                                rs.getInt("fetch_status"),
                                rs.getBoolean("fetch_ok"),
                                Math.max(0L, rs.getLong("latency_ms")),
                                bytes,
                                rs.getString("reason_skipped"),
                                toIso(rs.getTimestamp("recorded_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public List<RunChunkSample> listRunChunks(String runId, int limit) {
        if (!enabled) {
            return List.of();
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(500, limit));
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select run_id, url, title, chunk_text, terms_json, created_at "
                    + "from dataset_chunk where run_id = ? order by id desc limit ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                ps.setInt(2, safeLimit);
                try (ResultSet rs = ps.executeQuery()) {
                    List<RunChunkSample> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new RunChunkSample(
                                toStringSafe(rs.getObject("run_id")),
                                rs.getString("url"),
                                rs.getString("title"),
                                rs.getString("chunk_text"),
                                rs.getString("terms_json"),
                                toIso(rs.getTimestamp("created_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public List<CrawlRunEvent> listRunEvents(String runId, int limit) {
        if (!enabled) {
            return List.of();
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(1000, limit));
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select id, run_id, level, code, message, details_json, created_at "
                    + "from crawl_run_event where run_id = ? order by id desc limit ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, runUuid);
                ps.setInt(2, safeLimit);
                try (ResultSet rs = ps.executeQuery()) {
                    List<CrawlRunEvent> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new CrawlRunEvent(
                                rs.getLong("id"),
                                toStringSafe(rs.getObject("run_id")),
                                rs.getString("level"),
                                rs.getString("code"),
                                rs.getString("message"),
                                rs.getString("details_json"),
                                toIso(rs.getTimestamp("created_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public Map<String, Long> runStatusCounts() {
        if (!enabled) {
            return Map.of();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select status, count(*) as total from crawl_run group by status";
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                Map<String, Long> out = new LinkedHashMap<>();
                while (rs.next()) {
                    String key = rs.getString("status");
                    if (key != null && !key.isBlank()) {
                        out.put(key.toUpperCase(Locale.ROOT), rs.getLong("total"));
                    }
                }
                return out;
            }
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    public boolean appendRunEvent(String runId, String level, String code, String message, Map<String, Object> details) {
        if (!enabled) {
            return false;
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return false;
        }
        String normalizedLevel = normalizeOptional(level) == null ? "INFO" : level.trim().toUpperCase(Locale.ROOT);
        String normalizedCode = normalizeOptional(code) == null ? "RUN_EVENT" : code.trim().toUpperCase(Locale.ROOT);
        String normalizedMessage = normalizeOptional(message) == null ? "event" : message.trim();
        String detailsJson = null;
        try {
            if (details != null && !details.isEmpty()) {
                detailsJson = mapper.writeValueAsString(details);
            }
        } catch (Exception ignored) {
            detailsJson = null;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            insertRunEvent(conn, runUuid, normalizedLevel, normalizedCode, normalizedMessage, detailsJson);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public List<DatasetSummary> listDatasets() {
        if (!enabled) {
            return List.of();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select dataset_name, description, domain, owner, crawl_frequency, "
                    + "visibility, license, terms_of_use_url, source_attribution, "
                    + "last_update, latest_version, latest_published_version, quality_score, updated_at "
                    + "from dataset order by updated_at desc nulls last, dataset_name asc";
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                List<DatasetSummary> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new DatasetSummary(
                            rs.getString("dataset_name"),
                            rs.getString("description"),
                            rs.getString("domain"),
                            rs.getString("owner"),
                            rs.getString("crawl_frequency"),
                            rs.getString("visibility"),
                            rs.getString("license"),
                            rs.getString("terms_of_use_url"),
                            rs.getString("source_attribution"),
                            toIso(rs.getTimestamp("last_update")),
                            rs.getInt("latest_version"),
                            rs.getInt("latest_published_version"),
                            toDouble(rs, "quality_score"),
                            toIso(rs.getTimestamp("updated_at"))
                    ));
                }
                return out;
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public List<DatasetVersionSummary> listDatasetVersions(String datasetName) {
        if (!enabled || datasetName == null || datasetName.isBlank()) {
            return List.of();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try {
                return queryDatasetVersions(conn, normalizedDataset, true);
            } catch (Exception primary) {
                return queryDatasetVersions(conn, normalizedDataset, false);
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private List<DatasetVersionSummary> queryDatasetVersions(
            Connection conn,
            String datasetName,
            boolean includeSourceColumns
    ) throws Exception {
        String sql = includeSourceColumns
                ? "select dataset_name, dataset_version, run_id, status, output_path, pages_fetched, "
                + "chunks_written, quality_score, publish_status, publish_reason, published_at, "
                + "started_at, finished_at, created_at, source, source_ref "
                + "from dataset_version where dataset_name = ? order by dataset_version desc"
                : "select dataset_name, dataset_version, run_id, status, output_path, pages_fetched, "
                + "chunks_written, quality_score, publish_status, publish_reason, published_at, "
                + "started_at, finished_at, created_at "
                + "from dataset_version where dataset_name = ? order by dataset_version desc";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            try (ResultSet rs = ps.executeQuery()) {
                List<DatasetVersionSummary> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new DatasetVersionSummary(
                            rs.getString("dataset_name"),
                            rs.getInt("dataset_version"),
                            toStringSafe(rs.getObject("run_id")),
                            rs.getString("status"),
                            rs.getString("output_path"),
                            rs.getInt("pages_fetched"),
                            rs.getInt("chunks_written"),
                            toDouble(rs, "quality_score"),
                            rs.getString("publish_status"),
                            rs.getString("publish_reason"),
                            toIso(rs.getTimestamp("published_at")),
                            toIso(rs.getTimestamp("started_at")),
                            toIso(rs.getTimestamp("finished_at")),
                            toIso(rs.getTimestamp("created_at")),
                            includeSourceColumns ? rs.getString("source") : null,
                            includeSourceColumns ? rs.getString("source_ref") : null
                    ));
                }
                return out;
            }
        }
    }

    public Optional<Integer> latestDatasetVersion(String datasetName) {
        if (!enabled || datasetName == null || datasetName.isBlank()) {
            return Optional.empty();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select latest_version from dataset where dataset_name = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedDataset);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    int version = rs.getInt("latest_version");
                    return version > 0 ? Optional.of(version) : Optional.empty();
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<Integer> latestPublishedDatasetVersion(String datasetName) {
        if (!enabled || datasetName == null || datasetName.isBlank()) {
            return Optional.empty();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select latest_published_version from dataset where dataset_name = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedDataset);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    int version = rs.getInt("latest_published_version");
                    return version > 0 ? Optional.of(version) : Optional.empty();
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<Integer> previousDatasetVersion(String datasetName, int beforeVersion, boolean onlyPublished) {
        if (!enabled || datasetName == null || datasetName.isBlank() || beforeVersion <= 1) {
            return Optional.empty();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        String wherePublish = onlyPublished ? " and publish_status = 'PUBLISHED' " : " ";
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select dataset_version from dataset_version "
                    + "where dataset_name = ? and dataset_version < ?"
                    + wherePublish
                    + "order by dataset_version desc limit 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedDataset);
                ps.setInt(2, beforeVersion);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(rs.getInt("dataset_version"));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<DatasetChangeSummary> computeDatasetChanges(
            String datasetName,
            int fromVersion,
            int toVersion,
            int sampleLimit
    ) {
        if (!enabled || datasetName == null || datasetName.isBlank() || fromVersion <= 0 || toVersion <= 0 || fromVersion == toVersion) {
            return Optional.empty();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        int safeLimit = Math.max(1, Math.min(200, sampleLimit));

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            DiffCounts counts = queryDiffCounts(conn, normalizedDataset, fromVersion, toVersion);
            List<String> newUrls = queryNewUrls(conn, normalizedDataset, fromVersion, toVersion, safeLimit);
            List<String> removedUrls = queryRemovedUrls(conn, normalizedDataset, fromVersion, toVersion, safeLimit);
            List<DatasetChangedPage> changedUrls = queryChangedUrls(conn, normalizedDataset, fromVersion, toVersion, safeLimit);

            double base = Math.max(1d, Math.max(counts.fromTotal(), counts.toTotal()));
            double score = clamp01((counts.newPages() + counts.removedPages() + counts.changedPages()) / base);

            return Optional.of(new DatasetChangeSummary(
                    normalizedDataset,
                    fromVersion,
                    toVersion,
                    counts.newPages(),
                    counts.removedPages(),
                    counts.changedPages(),
                    score,
                    newUrls,
                    removedUrls,
                    changedUrls
            ));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public List<DatasetChunkSearchHit> searchDatasetChunks(
            String datasetName,
            int datasetVersion,
            String query,
            int limit,
            int offset
    ) {
        if (!enabled || datasetName == null || datasetName.isBlank() || datasetVersion <= 0) {
            return List.of();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        String safeQuery = query == null ? "" : query.trim();
        int safeLimit = Math.max(1, Math.min(200, limit));
        int safeOffset = Math.max(0, offset);

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select dataset_name, dataset_version, url, title, chunk_text, terms_json, "
                    + "case when ? = '' then null "
                    + "else ts_rank_cd(to_tsvector('simple', chunk_text), plainto_tsquery('simple', ?)) end as rank "
                    + "from dataset_chunk "
                    + "where dataset_name = ? and dataset_version = ? "
                    + "and (? = '' or to_tsvector('simple', chunk_text) @@ plainto_tsquery('simple', ?)) "
                    + "order by rank desc nulls last, id desc "
                    + "limit ? offset ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, safeQuery);
                ps.setString(2, safeQuery);
                ps.setString(3, normalizedDataset);
                ps.setInt(4, datasetVersion);
                ps.setString(5, safeQuery);
                ps.setString(6, safeQuery);
                ps.setInt(7, safeLimit);
                ps.setInt(8, safeOffset);
                try (ResultSet rs = ps.executeQuery()) {
                    List<DatasetChunkSearchHit> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new DatasetChunkSearchHit(
                                rs.getString("dataset_name"),
                                rs.getInt("dataset_version"),
                                rs.getString("url"),
                                rs.getString("title"),
                                rs.getString("chunk_text"),
                                rs.getString("terms_json"),
                                toDouble(rs, "rank")
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public List<DatasetPageSummary> listDatasetPages(
            String datasetName,
            int datasetVersion,
            String urlContains,
            String query,
            int limit,
            int offset
    ) {
        if (!enabled || datasetName == null || datasetName.isBlank() || datasetVersion <= 0) {
            return List.of();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        String safeQuery = query == null ? "" : query.trim();
        String urlLike = urlContains == null || urlContains.isBlank()
                ? ""
                : "%" + urlContains.trim().toLowerCase(Locale.ROOT) + "%";
        int safeLimit = Math.max(1, Math.min(200, limit));
        int safeOffset = Math.max(0, offset);

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select dataset_name, dataset_version, url, max(coalesce(title, '')) as title, "
                    + "count(*) as chunks, max(created_at) as last_seen_at "
                    + "from dataset_chunk "
                    + "where dataset_name = ? and dataset_version = ? "
                    + "and (? = '' or lower(url) like ?) "
                    + "and (? = '' or to_tsvector('simple', chunk_text) @@ plainto_tsquery('simple', ?)) "
                    + "group by dataset_name, dataset_version, url "
                    + "order by chunks desc, last_seen_at desc "
                    + "limit ? offset ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedDataset);
                ps.setInt(2, datasetVersion);
                ps.setString(3, urlLike);
                ps.setString(4, urlLike);
                ps.setString(5, safeQuery);
                ps.setString(6, safeQuery);
                ps.setInt(7, safeLimit);
                ps.setInt(8, safeOffset);
                try (ResultSet rs = ps.executeQuery()) {
                    List<DatasetPageSummary> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new DatasetPageSummary(
                                rs.getString("dataset_name"),
                                rs.getInt("dataset_version"),
                                rs.getString("url"),
                                rs.getString("title"),
                                rs.getInt("chunks"),
                                toIso(rs.getTimestamp("last_seen_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public boolean datasetVersionExists(String datasetName, int datasetVersion) {
        if (!enabled || datasetName == null || datasetName.isBlank() || datasetVersion <= 0) {
            return false;
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select 1 from dataset_version where dataset_name = ? and dataset_version = ? limit 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedDataset);
                ps.setInt(2, datasetVersion);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    public List<DatasetChunkExportRow> listDatasetChunkRows(String datasetName, int datasetVersion) {
        if (!enabled || datasetName == null || datasetName.isBlank() || datasetVersion <= 0) {
            return List.of();
        }
        String normalizedDataset = sanitizeDatasetName(datasetName);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select dataset_name, dataset_version, run_id, chunk_id, url, title, chunk_text, "
                    + "terms_json, chunk_sha, created_at "
                    + "from dataset_chunk where dataset_name = ? and dataset_version = ? order by id asc";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedDataset);
                ps.setInt(2, datasetVersion);
                try (ResultSet rs = ps.executeQuery()) {
                    List<DatasetChunkExportRow> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new DatasetChunkExportRow(
                                rs.getString("dataset_name"),
                                rs.getInt("dataset_version"),
                                toStringSafe(rs.getObject("run_id")),
                                rs.getString("chunk_id"),
                                rs.getString("url"),
                                rs.getString("title"),
                                rs.getString("chunk_text"),
                                rs.getString("terms_json"),
                                rs.getString("chunk_sha"),
                                toIso(rs.getTimestamp("created_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private void updateRun(
            CrawlRunContext runContext,
            String status,
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            String error,
            Map<String, Long> stats
    ) {
        if (!enabled || runContext == null || !runContext.persistedInMetadata()) {
            return;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            Instant now = Instant.now();
            String sql = "update crawl_run set status = ?, finished_at = ?, pages_fetched = ?, chunks_written = ?, "
                    + "output_path = ?, error = ?, stats_json = ?, stopped_at = ? where run_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, status);
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setInt(3, Math.max(0, pagesFetched));
                ps.setInt(4, Math.max(0, chunksWritten));
                ps.setString(5, outputPath);
                ps.setString(6, error);
                ps.setString(7, mapper.writeValueAsString(stats == null ? Map.of() : stats));
                ps.setTimestamp(8, Timestamp.from(now));
                ps.setObject(9, UUID.fromString(runContext.runId()));
                ps.executeUpdate();
            }
            String eventCode = "RUN_" + (status == null ? "UPDATED" : status.toUpperCase(Locale.ROOT));
            String detailsJson = mapper.writeValueAsString(stats == null ? Map.of() : stats);
            insertRunEvent(
                    conn,
                    UUID.fromString(runContext.runId()),
                    "INFO",
                    eventCode,
                    "Run status changed to " + status + ".",
                    detailsJson
            );
        } catch (Exception ignored) {
        }
    }

    private boolean updateRunRequestedAt(String runId, String column) {
        if (!enabled) {
            return false;
        }
        UUID runUuid = parseRunId(runId);
        if (runUuid == null) {
            return false;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update crawl_run set " + column + " = coalesce(" + column + ", ?) where run_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setTimestamp(1, Timestamp.from(Instant.now()));
                ps.setObject(2, runUuid);
                boolean updated = ps.executeUpdate() > 0;
                if (updated) {
                    String code = "pause_requested_at".equals(column) ? "RUN_PAUSE_REQUESTED" : "RUN_CANCEL_REQUESTED";
                    String message = "pause_requested_at".equals(column)
                            ? "Pause requested for run."
                            : "Cancel requested for run.";
                    insertRunEvent(conn, runUuid, "WARN", code, message, null);
                }
                return updated;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    private void insertRunEvent(
            Connection conn,
            UUID runUuid,
            String level,
            String code,
            String message,
            String detailsJson
    ) throws Exception {
        if (runUuid == null || level == null || code == null || message == null) {
            return;
        }
        String sql = "insert into crawl_run_event (run_id, level, code, message, details_json, created_at) "
                + "values (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, runUuid);
            ps.setString(2, level);
            ps.setString(3, code);
            ps.setString(4, message);
            ps.setString(5, detailsJson);
            ps.setTimestamp(6, Timestamp.from(Instant.now()));
            ps.executeUpdate();
        }
    }

    private long previousPublishedChunks(Connection conn, String datasetName, int beforeVersion) throws Exception {
        String sql = "select chunks_written from dataset_version "
                + "where dataset_name = ? and dataset_version < ? and publish_status = 'PUBLISHED' "
                + "order by dataset_version desc limit 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setInt(2, beforeVersion);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return 0L;
                }
                return Math.max(0L, rs.getLong("chunks_written"));
            }
        }
    }

    private static PublishDecision evaluatePublishDecision(
            CrawlRequest request,
            Map<String, Long> stats,
            int pagesFetched,
            int chunksWritten,
            double qualityScore,
            long previousPublishedChunks
    ) {
        boolean enforce = request == null || request.isEnforcePublishGate();
        double minQuality = request == null ? 0.35d : clamp01(request.getPublishMinQualityScore());
        double maxFailureRate = request == null ? 0.40d : clamp01(request.getPublishMaxFailureRate());
        double maxDuplicateRate = request == null ? 0.70d : clamp01(request.getPublishMaxDuplicateRatio());
        int minChunks = request == null ? 1 : Math.max(0, request.getPublishMinChunks());
        double minVolumeRatio = request == null ? 0.30d : clamp01(request.getPublishMinVolumeRatio());

        long fetchedOk = Math.max(0L, readStat(stats, "fetchedOk", pagesFetched));
        long fetchedFail = Math.max(0L, readStat(stats, "fetchedFail", 0));
        long duplicates = Math.max(0L, readStat(stats, "skippedDupeContent", 0));
        long fetchedTotal = Math.max(1L, fetchedOk + fetchedFail);
        double failureRate = fetchedFail / (double) fetchedTotal;
        double duplicateRate = duplicates / (double) fetchedTotal;
        double volumeRatio = previousPublishedChunks <= 0L
                ? 1.0d
                : (chunksWritten / (double) Math.max(1L, previousPublishedChunks));

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("qualityScore", qualityScore);
        metrics.put("minQualityScore", minQuality);
        metrics.put("failureRate", failureRate);
        metrics.put("maxFailureRate", maxFailureRate);
        metrics.put("duplicateRate", duplicateRate);
        metrics.put("maxDuplicateRate", maxDuplicateRate);
        metrics.put("chunksWritten", chunksWritten);
        metrics.put("minChunks", minChunks);
        metrics.put("previousPublishedChunks", previousPublishedChunks);
        metrics.put("volumeRatio", volumeRatio);
        metrics.put("minVolumeRatio", minVolumeRatio);

        if (!enforce) {
            metrics.put("gate", "DISABLED");
            return new PublishDecision(true, "GATE_DISABLED", metrics);
        }

        if (qualityScore < minQuality) {
            return new PublishDecision(false, "LOW_QUALITY_SCORE", metrics);
        }
        if (failureRate > maxFailureRate) {
            return new PublishDecision(false, "HIGH_FAILURE_RATE", metrics);
        }
        if (duplicateRate > maxDuplicateRate) {
            return new PublishDecision(false, "HIGH_DUPLICATE_RATE", metrics);
        }
        if (chunksWritten < minChunks) {
            return new PublishDecision(false, "LOW_CHUNKS_VOLUME", metrics);
        }
        if (previousPublishedChunks > 0L && volumeRatio < minVolumeRatio) {
            return new PublishDecision(false, "LOW_VOLUME_RATIO", metrics);
        }

        return new PublishDecision(true, "OK", metrics);
    }

    private static long readStat(Map<String, Long> stats, String key, int defaultValue) {
        if (stats == null || key == null) {
            return Math.max(0L, defaultValue);
        }
        return stats.getOrDefault(key, (long) Math.max(0, defaultValue));
    }

    private void upsertDatasetRegistry(
            CrawlRunContext runContext,
            CrawlRequest request,
            String outputPath,
            int pagesFetched,
            int chunksWritten,
            Map<String, Long> stats
    ) {
        if (!enabled || runContext == null || !runContext.persistedInMetadata()) {
            return;
        }

        String datasetName = sanitizeDatasetName(runContext.datasetName());
        String description = normalizeOptional(request == null ? null : request.getDatasetDescription());
        String owner = normalizeOptional(request == null ? null : request.getDatasetOwner());
        String crawlFrequency = normalizeOptional(request == null ? null : request.getCrawlFrequency());
        String visibility = normalizeVisibility(request == null ? null : request.getDatasetVisibility());
        String license = normalizeOptional(request == null ? null : request.getDatasetLicense());
        String termsOfUseUrl = normalizeOptional(request == null ? null : request.getDatasetTermsOfUseUrl());
        String sourceAttribution = normalizeOptional(request == null ? null : request.getDatasetSourceAttribution());
        String domain = domainFromRequest(request);
        double qualityScore = deriveDatasetQualityScore(stats, pagesFetched, chunksWritten);

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            Instant now = Instant.now();
            long previousPublishedChunks = previousPublishedChunks(conn, datasetName, runContext.datasetVersion());
            PublishDecision publishDecision = evaluatePublishDecision(
                    request,
                    stats,
                    pagesFetched,
                    chunksWritten,
                    qualityScore,
                    previousPublishedChunks
            );
            int latestPublishedVersion = publishDecision.published() ? runContext.datasetVersion() : 0;
            String qualityGateJson = mapper.writeValueAsString(publishDecision.metrics());

            String datasetSql = "insert into dataset ("
                    + "dataset_name, description, domain, owner, crawl_frequency, "
                    + "visibility, license, terms_of_use_url, source_attribution, "
                    + "last_update, latest_version, latest_published_version, quality_score, created_at, updated_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (dataset_name) do update set "
                    + "description = coalesce(excluded.description, dataset.description), "
                    + "domain = coalesce(excluded.domain, dataset.domain), "
                    + "owner = coalesce(excluded.owner, dataset.owner), "
                    + "crawl_frequency = coalesce(excluded.crawl_frequency, dataset.crawl_frequency), "
                    + "visibility = coalesce(excluded.visibility, dataset.visibility), "
                    + "license = coalesce(excluded.license, dataset.license), "
                    + "terms_of_use_url = coalesce(excluded.terms_of_use_url, dataset.terms_of_use_url), "
                    + "source_attribution = coalesce(excluded.source_attribution, dataset.source_attribution), "
                    + "last_update = excluded.last_update, "
                    + "latest_version = greatest(dataset.latest_version, excluded.latest_version), "
                    + "latest_published_version = greatest(dataset.latest_published_version, excluded.latest_published_version), "
                    + "quality_score = excluded.quality_score, "
                    + "updated_at = excluded.updated_at";

            try (PreparedStatement ps = conn.prepareStatement(datasetSql)) {
                ps.setString(1, datasetName);
                ps.setString(2, description);
                ps.setString(3, domain);
                ps.setString(4, owner);
                ps.setString(5, crawlFrequency);
                ps.setString(6, visibility);
                ps.setString(7, license);
                ps.setString(8, termsOfUseUrl);
                ps.setString(9, sourceAttribution);
                ps.setTimestamp(10, Timestamp.from(now));
                ps.setInt(11, runContext.datasetVersion());
                ps.setInt(12, latestPublishedVersion);
                ps.setDouble(13, qualityScore);
                ps.setTimestamp(14, Timestamp.from(now));
                ps.setTimestamp(15, Timestamp.from(now));
                ps.executeUpdate();
            }

            String datasetVersionSql = "insert into dataset_version ("
                    + "dataset_name, dataset_version, run_id, status, output_path, pages_fetched, chunks_written, "
                    + "quality_score, publish_status, publish_reason, published_at, quality_gate_json, "
                    + "started_at, finished_at, created_at, source, source_ref"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, "
                    + "(select started_at from crawl_run where run_id = ?), "
                    + "(select finished_at from crawl_run where run_id = ?), ?, ?, ?) "
                    + "on conflict (dataset_name, dataset_version) do update set "
                    + "status = excluded.status, "
                    + "output_path = excluded.output_path, "
                    + "pages_fetched = excluded.pages_fetched, "
                    + "chunks_written = excluded.chunks_written, "
                    + "quality_score = excluded.quality_score, "
                    + "publish_status = excluded.publish_status, "
                    + "publish_reason = excluded.publish_reason, "
                    + "published_at = excluded.published_at, "
                    + "quality_gate_json = excluded.quality_gate_json, "
                    + "started_at = excluded.started_at, "
                    + "finished_at = excluded.finished_at, "
                    + "source = excluded.source, "
                    + "source_ref = excluded.source_ref";

            UUID runUuid = UUID.fromString(runContext.runId());
            try (PreparedStatement ps = conn.prepareStatement(datasetVersionSql)) {
                ps.setString(1, datasetName);
                ps.setInt(2, runContext.datasetVersion());
                ps.setObject(3, runUuid);
                ps.setString(4, "COMPLETED");
                ps.setString(5, outputPath);
                ps.setInt(6, Math.max(0, pagesFetched));
                ps.setInt(7, Math.max(0, chunksWritten));
                ps.setDouble(8, qualityScore);
                ps.setString(9, publishDecision.published() ? "PUBLISHED" : "REJECTED");
                ps.setString(10, publishDecision.reason());
                if (publishDecision.published()) {
                    ps.setTimestamp(11, Timestamp.from(now));
                } else {
                    ps.setNull(11, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
                }
                ps.setString(12, qualityGateJson);
                ps.setObject(13, runUuid);
                ps.setObject(14, runUuid);
                ps.setTimestamp(15, Timestamp.from(now));
                ps.setString(16, "CRAWLER_RUN");
                ps.setString(17, firstNonBlank(outputPath, runContext.runId()));
                ps.executeUpdate();
            }

            String statsSql = "insert into dataset_stats ("
                    + "dataset_name, dataset_version, run_id, pages_fetched, chunks_written, quality_score, stats_json, recorded_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (run_id) do update set "
                    + "pages_fetched = excluded.pages_fetched, "
                    + "chunks_written = excluded.chunks_written, "
                    + "quality_score = excluded.quality_score, "
                    + "stats_json = excluded.stats_json, "
                    + "recorded_at = excluded.recorded_at";
            try (PreparedStatement ps = conn.prepareStatement(statsSql)) {
                ps.setString(1, datasetName);
                ps.setInt(2, runContext.datasetVersion());
                ps.setObject(3, runUuid);
                ps.setInt(4, Math.max(0, pagesFetched));
                ps.setInt(5, Math.max(0, chunksWritten));
                ps.setDouble(6, qualityScore);
                ps.setString(7, mapper.writeValueAsString(stats == null ? Map.of() : stats));
                ps.setTimestamp(8, Timestamp.from(now));
                ps.executeUpdate();
            }

            conn.commit();
        } catch (Exception ignored) {
        }
    }

    private DiffCounts queryDiffCounts(Connection conn, String datasetName, int fromVersion, int toVersion) throws Exception {
        String sql = "with from_pages as ("
                + "  select url, md5(string_agg(chunk_sha, ',' order by chunk_sha)) as page_hash "
                + "  from dataset_chunk where dataset_name = ? and dataset_version = ? group by url"
                + "), to_pages as ("
                + "  select url, md5(string_agg(chunk_sha, ',' order by chunk_sha)) as page_hash "
                + "  from dataset_chunk where dataset_name = ? and dataset_version = ? group by url"
                + ") "
                + "select "
                + "  (select count(*) from to_pages t left join from_pages f on f.url = t.url where f.url is null) as new_pages, "
                + "  (select count(*) from from_pages f left join to_pages t on t.url = f.url where t.url is null) as removed_pages, "
                + "  (select count(*) from from_pages f join to_pages t on t.url = f.url where f.page_hash <> t.page_hash) as changed_pages, "
                + "  (select count(*) from from_pages) as from_total, "
                + "  (select count(*) from to_pages) as to_total";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setInt(2, fromVersion);
            ps.setString(3, datasetName);
            ps.setInt(4, toVersion);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new DiffCounts(0, 0, 0, 0, 0);
                }
                return new DiffCounts(
                        rs.getLong("new_pages"),
                        rs.getLong("removed_pages"),
                        rs.getLong("changed_pages"),
                        rs.getLong("from_total"),
                        rs.getLong("to_total")
                );
            }
        }
    }

    private List<String> queryNewUrls(Connection conn, String datasetName, int fromVersion, int toVersion, int limit) throws Exception {
        String sql = "with from_pages as ("
                + "  select distinct url from dataset_chunk where dataset_name = ? and dataset_version = ?"
                + "), to_pages as ("
                + "  select distinct url from dataset_chunk where dataset_name = ? and dataset_version = ?"
                + ") "
                + "select t.url from to_pages t left join from_pages f on f.url = t.url "
                + "where f.url is null order by t.url limit ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setInt(2, fromVersion);
            ps.setString(3, datasetName);
            ps.setInt(4, toVersion);
            ps.setInt(5, limit);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(rs.getString("url"));
                }
                return out;
            }
        }
    }

    private List<String> queryRemovedUrls(Connection conn, String datasetName, int fromVersion, int toVersion, int limit) throws Exception {
        String sql = "with from_pages as ("
                + "  select distinct url from dataset_chunk where dataset_name = ? and dataset_version = ?"
                + "), to_pages as ("
                + "  select distinct url from dataset_chunk where dataset_name = ? and dataset_version = ?"
                + ") "
                + "select f.url from from_pages f left join to_pages t on t.url = f.url "
                + "where t.url is null order by f.url limit ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setInt(2, fromVersion);
            ps.setString(3, datasetName);
            ps.setInt(4, toVersion);
            ps.setInt(5, limit);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(rs.getString("url"));
                }
                return out;
            }
        }
    }

    private List<DatasetChangedPage> queryChangedUrls(Connection conn, String datasetName, int fromVersion, int toVersion, int limit) throws Exception {
        String sql = "with from_pages as ("
                + "  select url, md5(string_agg(chunk_sha, ',' order by chunk_sha)) as page_hash "
                + "  from dataset_chunk where dataset_name = ? and dataset_version = ? group by url"
                + "), to_pages as ("
                + "  select url, md5(string_agg(chunk_sha, ',' order by chunk_sha)) as page_hash "
                + "  from dataset_chunk where dataset_name = ? and dataset_version = ? group by url"
                + ") "
                + "select f.url, f.page_hash as from_hash, t.page_hash as to_hash "
                + "from from_pages f join to_pages t on t.url = f.url "
                + "where f.page_hash <> t.page_hash "
                + "order by f.url limit ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setInt(2, fromVersion);
            ps.setString(3, datasetName);
            ps.setInt(4, toVersion);
            ps.setInt(5, limit);
            try (ResultSet rs = ps.executeQuery()) {
                List<DatasetChangedPage> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new DatasetChangedPage(
                            rs.getString("url"),
                            rs.getString("from_hash"),
                            rs.getString("to_hash")
                    ));
                }
                return out;
            }
        }
    }

    private int nextDatasetVersion(Connection conn, String datasetName) throws Exception {
        String sql = "insert into dataset_version_counter (dataset_name, last_version) values (?, 1) "
                + "on conflict (dataset_name) do update "
                + "set last_version = dataset_version_counter.last_version + 1 "
                + "returning last_version";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        return 1;
    }

    private synchronized void ensureSchema(Connection conn) throws Exception {
        if (schemaReady.get()) {
            return;
        }

        if (flywayEnabled) {
            try {
                Flyway flyway = Flyway.configure()
                        .dataSource(jdbcUrl, username, password)
                        .locations("classpath:db/migration")
                        .validateOnMigrate(flywayValidateOnMigrate)
                        .baselineOnMigrate(flywayBaselineOnMigrate)
                        .load();
                flyway.migrate();
                schemaReady.set(true);
                return;
            } catch (Exception e) {
                if (!autoCreate) {
                    throw e;
                }
            }
        }

        if (autoCreate) {
            runAutoCreateFallback(conn);
        }
        schemaReady.set(true);
    }

    private void runAutoCreateFallback(Connection conn) throws Exception {
        try (PreparedStatement ignored0 = conn.prepareStatement(
                "create table if not exists dataset_version_counter ("
                        + "dataset_name varchar(255) primary key, "
                        + "last_version integer not null"
                        + ")"
        )) {
            ignored0.execute();
        }

        try (PreparedStatement ignored1 = conn.prepareStatement(
                "create table if not exists crawl_run ("
                        + "run_id uuid primary key, "
                        + "dataset_name varchar(255) not null, "
                        + "dataset_version integer not null, "
                        + "request_json text not null, "
                        + "status varchar(32) not null, "
                        + "started_at timestamptz not null, "
                        + "finished_at timestamptz null, "
                        + "cancel_requested_at timestamptz null, "
                        + "pause_requested_at timestamptz null, "
                        + "stopped_at timestamptz null, "
                        + "output_path text null, "
                        + "pages_fetched integer not null default 0, "
                        + "chunks_written integer not null default 0, "
                        + "error text null, "
                        + "stats_json text null"
                        + ")"
        )) {
            ignored1.execute();
        }

        try (PreparedStatement ignored2 = conn.prepareStatement(
                "create unique index if not exists ux_crawl_run_dataset_version "
                        + "on crawl_run(dataset_name, dataset_version)"
        )) {
            ignored2.execute();
        }

        try (PreparedStatement ignored2a = conn.prepareStatement(
                "alter table crawl_run add column if not exists cancel_requested_at timestamptz null"
        )) {
            ignored2a.execute();
        }

        try (PreparedStatement ignored2b = conn.prepareStatement(
                "alter table crawl_run add column if not exists pause_requested_at timestamptz null"
        )) {
            ignored2b.execute();
        }

        try (PreparedStatement ignored2c = conn.prepareStatement(
                "alter table crawl_run add column if not exists stopped_at timestamptz null"
        )) {
            ignored2c.execute();
        }

        try (PreparedStatement ignored2d = conn.prepareStatement(
                "create index if not exists ix_crawl_run_status on crawl_run(status)"
        )) {
            ignored2d.execute();
        }

        try (PreparedStatement ignored2e = conn.prepareStatement(
                "create table if not exists crawl_run_event ("
                        + "id bigserial primary key, "
                        + "run_id uuid not null references crawl_run(run_id) on delete cascade, "
                        + "level varchar(16) not null, "
                        + "code varchar(64) not null, "
                        + "message text not null, "
                        + "details_json text null, "
                        + "created_at timestamptz not null default now()"
                        + ")"
        )) {
            ignored2e.execute();
        }

        try (PreparedStatement ignored2f = conn.prepareStatement(
                "create index if not exists ix_crawl_run_event_run_id "
                        + "on crawl_run_event(run_id, id desc)"
        )) {
            ignored2f.execute();
        }

        try (PreparedStatement ignored3 = conn.prepareStatement(
                "create table if not exists crawl_page ("
                        + "id bigserial primary key, "
                        + "run_id uuid not null references crawl_run(run_id) on delete cascade, "
                        + "url text not null, "
                        + "fetch_status integer not null, "
                        + "fetch_ok boolean not null, "
                        + "latency_ms bigint not null default 0, "
                        + "response_bytes bigint null, "
                        + "raw_path text null, "
                        + "text_chars integer null, "
                        + "content_hash varchar(64) null, "
                        + "chunks_written integer not null default 0, "
                        + "quality_score double precision null, "
                        + "reason_skipped varchar(128) null, "
                        + "original_bytes_sha varchar(64) null, "
                        + "decoded_text_sha varchar(64) null, "
                        + "detected_charset varchar(64) null, "
                        + "decode_fallback_used boolean null, "
                        + "recorded_at timestamptz not null"
                        + ")"
        )) {
            ignored3.execute();
        }

        try (PreparedStatement ignored4 = conn.prepareStatement(
                "create index if not exists ix_crawl_page_run_id on crawl_page(run_id)"
        )) {
            ignored4.execute();
        }

        try (PreparedStatement ignored5 = conn.prepareStatement(
                "create index if not exists ix_crawl_page_url on crawl_page(url)"
        )) {
            ignored5.execute();
        }

        try (PreparedStatement ignored6 = conn.prepareStatement(
                "create index if not exists ix_crawl_page_reason on crawl_page(reason_skipped)"
        )) {
            ignored6.execute();
        }

        try (PreparedStatement ignored7 = conn.prepareStatement(
                "create table if not exists dataset ("
                        + "dataset_name varchar(255) primary key, "
                        + "description text null, "
                        + "domain varchar(255) null, "
                        + "owner varchar(255) null, "
                        + "crawl_frequency varchar(64) null, "
                        + "visibility varchar(32) not null default 'private', "
                        + "license varchar(64) null, "
                        + "terms_of_use_url text null, "
                        + "source_attribution text null, "
                        + "last_update timestamptz null, "
                        + "latest_version integer not null default 0, "
                        + "latest_published_version integer not null default 0, "
                        + "quality_score double precision null, "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ignored7.execute();
        }

        try (PreparedStatement ignored7a = conn.prepareStatement(
                "alter table dataset add column if not exists visibility varchar(32) not null default 'private'"
        )) {
            ignored7a.execute();
        }

        try (PreparedStatement ignored7b = conn.prepareStatement(
                "alter table dataset add column if not exists license varchar(64) null"
        )) {
            ignored7b.execute();
        }

        try (PreparedStatement ignored7c = conn.prepareStatement(
                "alter table dataset add column if not exists terms_of_use_url text null"
        )) {
            ignored7c.execute();
        }

        try (PreparedStatement ignored7d = conn.prepareStatement(
                "alter table dataset add column if not exists source_attribution text null"
        )) {
            ignored7d.execute();
        }

        try (PreparedStatement ignored7e = conn.prepareStatement(
                "alter table dataset add column if not exists latest_published_version integer not null default 0"
        )) {
            ignored7e.execute();
        }

        try (PreparedStatement ignored8 = conn.prepareStatement(
                "create table if not exists dataset_version ("
                        + "id bigserial primary key, "
                        + "dataset_name varchar(255) not null references dataset(dataset_name) on delete cascade, "
                        + "dataset_version integer not null, "
                        + "run_id uuid not null unique references crawl_run(run_id) on delete cascade, "
                        + "status varchar(32) not null, "
                        + "output_path text null, "
                        + "pages_fetched integer not null default 0, "
                        + "chunks_written integer not null default 0, "
                        + "quality_score double precision null, "
                        + "publish_status varchar(32) not null default 'PUBLISHED', "
                        + "publish_reason text null, "
                        + "published_at timestamptz null, "
                        + "quality_gate_json text null, "
                        + "started_at timestamptz null, "
                        + "finished_at timestamptz null, "
                        + "source varchar(32) not null default 'CRAWLER_RUN', "
                        + "source_ref text null, "
                        + "created_at timestamptz not null default now(), "
                        + "unique(dataset_name, dataset_version)"
                        + ")"
        )) {
            ignored8.execute();
        }

        try (PreparedStatement ignored9 = conn.prepareStatement(
                "create index if not exists ix_dataset_version_dataset "
                        + "on dataset_version(dataset_name, dataset_version desc)"
        )) {
            ignored9.execute();
        }

        try (PreparedStatement ignored10 = conn.prepareStatement(
                "create index if not exists ix_dataset_version_status on dataset_version(status)"
        )) {
            ignored10.execute();
        }

        try (PreparedStatement ignored10a = conn.prepareStatement(
                "alter table dataset_version add column if not exists publish_status varchar(32) not null default 'PUBLISHED'"
        )) {
            ignored10a.execute();
        }

        try (PreparedStatement ignored10b = conn.prepareStatement(
                "alter table dataset_version add column if not exists publish_reason text null"
        )) {
            ignored10b.execute();
        }

        try (PreparedStatement ignored10c = conn.prepareStatement(
                "alter table dataset_version add column if not exists published_at timestamptz null"
        )) {
            ignored10c.execute();
        }

        try (PreparedStatement ignored10d = conn.prepareStatement(
                "alter table dataset_version add column if not exists quality_gate_json text null"
        )) {
            ignored10d.execute();
        }

        try (PreparedStatement ignored10da = conn.prepareStatement(
                "alter table dataset_version add column if not exists source varchar(32) not null default 'CRAWLER_RUN'"
        )) {
            ignored10da.execute();
        }

        try (PreparedStatement ignored10db = conn.prepareStatement(
                "alter table dataset_version add column if not exists source_ref text null"
        )) {
            ignored10db.execute();
        }

        try (PreparedStatement ignored10e = conn.prepareStatement(
                "create index if not exists ix_dataset_version_publish_status "
                        + "on dataset_version(dataset_name, publish_status, dataset_version desc)"
        )) {
            ignored10e.execute();
        }

        try (PreparedStatement ignored10f = conn.prepareStatement(
                "create index if not exists ix_dataset_version_source "
                        + "on dataset_version(source, dataset_name, dataset_version desc)"
        )) {
            ignored10f.execute();
        }

        try (PreparedStatement ignored11 = conn.prepareStatement(
                "create table if not exists dataset_stats ("
                        + "id bigserial primary key, "
                        + "dataset_name varchar(255) not null references dataset(dataset_name) on delete cascade, "
                        + "dataset_version integer not null, "
                        + "run_id uuid not null unique references crawl_run(run_id) on delete cascade, "
                        + "pages_fetched integer not null default 0, "
                        + "chunks_written integer not null default 0, "
                        + "quality_score double precision null, "
                        + "stats_json text null, "
                        + "recorded_at timestamptz not null default now()"
                        + ")"
        )) {
            ignored11.execute();
        }

        try (PreparedStatement ignored12 = conn.prepareStatement(
                "create index if not exists ix_dataset_stats_dataset "
                        + "on dataset_stats(dataset_name, dataset_version desc)"
        )) {
            ignored12.execute();
        }

        try (PreparedStatement ignored13 = conn.prepareStatement(
                "create table if not exists dataset_chunk ("
                        + "id bigserial primary key, "
                        + "dataset_name varchar(255) not null references dataset(dataset_name) on delete cascade, "
                        + "dataset_version integer not null, "
                        + "run_id uuid not null references crawl_run(run_id) on delete cascade, "
                        + "chunk_id varchar(64) not null, "
                        + "url text not null, "
                        + "title text null, "
                        + "chunk_text text not null, "
                        + "terms_json text null, "
                        + "chunk_sha varchar(64) not null, "
                        + "created_at timestamptz not null default now(), "
                        + "unique(dataset_name, dataset_version, chunk_sha)"
                        + ")"
        )) {
            ignored13.execute();
        }

        try (PreparedStatement ignored14 = conn.prepareStatement(
                "create index if not exists ix_dataset_chunk_dataset_version "
                        + "on dataset_chunk(dataset_name, dataset_version, id desc)"
        )) {
            ignored14.execute();
        }

        try (PreparedStatement ignored15 = conn.prepareStatement(
                "create index if not exists ix_dataset_chunk_url "
                        + "on dataset_chunk(dataset_name, dataset_version, url)"
        )) {
            ignored15.execute();
        }

        try (PreparedStatement ignored16 = conn.prepareStatement(
                "create index if not exists ix_dataset_chunk_run on dataset_chunk(run_id)"
        )) {
            ignored16.execute();
        }

        try (PreparedStatement ignored17 = conn.prepareStatement(
                "create index if not exists ix_dataset_chunk_fts "
                        + "on dataset_chunk using gin (to_tsvector('simple', chunk_text))"
        )) {
            ignored17.execute();
        }
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    private void validateConfiguration() {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new IllegalStateException("crawler.metadata.jdbc-url is required when metadata is enabled.");
        }
    }

    private static UUID parseRunId(String runId) {
        if (runId == null || runId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(runId.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static Instant toInstant(Timestamp ts) {
        if (ts == null) {
            return null;
        }
        return ts.toInstant();
    }

    private static String toIso(Timestamp ts) {
        if (ts == null) {
            return null;
        }
        return ts.toInstant().toString();
    }

    private static String toIso(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static Double toDouble(ResultSet rs, String column) throws Exception {
        double value = rs.getDouble(column);
        if (rs.wasNull()) {
            return null;
        }
        return value;
    }

    private static String toStringSafe(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isBlank() ? null : normalized;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private static String normalizeVisibility(String visibility) {
        String normalized = normalizeOptional(visibility);
        if (normalized == null) {
            return "private";
        }
        String low = normalized.toLowerCase(Locale.ROOT);
        return switch (low) {
            case "public", "private", "unlisted" -> low;
            default -> "private";
        };
    }

    private static String domainFromRequest(CrawlRequest request) {
        if (request == null || request.getSeeds() == null || request.getSeeds().isEmpty()) {
            return null;
        }
        for (String seed : request.getSeeds()) {
            if (seed == null || seed.isBlank()) {
                continue;
            }
            try {
                URI uri = URI.create(seed.trim());
                String host = uri.getHost();
                if (host != null && !host.isBlank()) {
                    return host.toLowerCase(Locale.ROOT);
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static double deriveDatasetQualityScore(Map<String, Long> stats, int pagesFetched, int chunksWritten) {
        if (stats == null || stats.isEmpty()) {
            return clamp01(chunksWritten / (double) Math.max(1, pagesFetched));
        }
        long fetchedOk = Math.max(1L, stats.getOrDefault("fetchedOk", (long) Math.max(1, pagesFetched)));
        long extracted = stats.getOrDefault("extractedPagesWithText", 0L);
        long chunks = stats.getOrDefault("chunksWritten", (long) Math.max(0, chunksWritten));

        double extractionRatio = extracted / (double) fetchedOk;
        double chunkDensity = chunks / (double) Math.max(1L, extracted);
        double densityScore = clamp01(chunkDensity / 4.0d);
        return clamp01((extractionRatio * 0.7d) + (densityScore * 0.3d));
    }

    private static double clamp01(double value) {
        return Math.max(0d, Math.min(1d, value));
    }

    private static String resolveDatasetName(CrawlRequest request) {
        if (request.getDatasetName() != null && !request.getDatasetName().isBlank()) {
            return sanitizeDatasetName(request.getDatasetName());
        }
        String outputPath = request.getOutputPath() == null ? "dataset" : request.getOutputPath().trim();
        String fileName = Path.of(outputPath).getFileName() == null
                ? outputPath
                : Path.of(outputPath).getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        return sanitizeDatasetName(stem.isBlank() ? "dataset" : stem);
    }

    private static String sanitizeDatasetName(String input) {
        String normalized = input.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\-_]+", "-");
        normalized = normalized.replaceAll("-{2,}", "-").replaceAll("^-+", "").replaceAll("-+$", "");
        return normalized.isBlank() ? "dataset" : normalized;
    }

    public record RunControlStatus(
            String runId,
            String status,
            Instant pauseRequestedAt,
            Instant cancelRequestedAt,
            Instant stoppedAt,
            Instant startedAt,
            Instant finishedAt
    ) {
    }

    private record DiffCounts(
            long newPages,
            long removedPages,
            long changedPages,
            long fromTotal,
            long toTotal
    ) {
    }

    private record PublishDecision(
            boolean published,
            String reason,
            Map<String, Object> metrics
    ) {
    }

    public record DatasetRegistryAvailability(
            boolean metadataEnabled,
            boolean reachable,
            long totalDatasets,
            String failureReason
    ) {
        public boolean isEmpty() {
            return reachable && totalDatasets <= 0L;
        }
    }
}
