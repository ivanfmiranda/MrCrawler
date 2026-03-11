package tools.dataset;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DatasetMetadataRegistrySync {
    private static final Pattern DATASET_FILE_PATTERN = Pattern.compile("(?i)^(.+)-v\\d{4}(?:\\..+)?\\.jsonl$");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final AtomicBoolean SCHEMA_READY = new AtomicBoolean(false);

    private DatasetMetadataRegistrySync() {
    }

    static void trySync(
            Path outputPath,
            Map<String, Object> manifest,
            DatasetQualityGate.Result gate
    ) {
        Config config = Config.fromRuntime();
        if (!config.enabled || config.jdbcUrl.isBlank()) {
            return;
        }
        if (manifest == null || manifest.isEmpty()) {
            return;
        }
        try (Connection conn = openConnection(config)) {
            ensureSchema(conn, config);
            conn.setAutoCommit(false);
            String outputRaw = firstNonBlank(stringAt(manifest, "output", "path"), outputPath == null ? "" : outputPath.toString());
            String datasetName = deriveDatasetName(outputRaw, outputPath);
            int datasetVersion = Math.max(1, intAt(manifest, "datasetVersion", 1));
            long rowsIn = Math.max(0L, longAt(manifest, "input", "rows"));
            long rowsOut = Math.max(0L, longAt(manifest, "output", "rows"));
            String startedAtIso = firstNonBlank(stringAt(manifest, "run", "startedAt"), Instant.now().toString());
            String finishedAtIso = firstNonBlank(stringAt(manifest, "run", "finishedAt"), Instant.now().toString());
            Timestamp startedAt = parseTimestamp(startedAtIso, Instant.now());
            Timestamp finishedAt = parseTimestamp(finishedAtIso, Instant.now());
            boolean gatePassed = gate == null ? boolAt(manifest, true, "gate", "passed") : gate.passed();
            String gateFailures = gate == null ? "" : String.join("; ", gate.failures());
            double qualityScore = readQualityScore(gate, manifest);
            String gateJson = writeJson(safeObjectAt(manifest, "gate"));
            UUID runId = resolveRunId(conn, datasetName, datasetVersion);
            boolean artifactsPresent = hasDatasetArtifact(outputPath, outputRaw);
            String status = resolveSyncStatus(gatePassed, artifactsPresent);
            String publishStatus = resolvePublishStatus(gatePassed, artifactsPresent);
            String publishReason = resolvePublishReason(gatePassed, artifactsPresent, gateFailures);
            Timestamp publishedAt = "PUBLISHED".equals(publishStatus) ? finishedAt : null;
            String sourceRef = firstNonBlank(
                    stringAt(manifest, "sync", "sourceRef"),
                    stringAt(manifest, "metadata", "sourceRef"),
                    inferManifestPath(outputPath)
            );

            upsertDataset(conn, datasetName, qualityScore, datasetVersion, "PUBLISHED".equals(publishStatus), finishedAt);
            upsertCrawlRun(
                    conn,
                    runId,
                    datasetName,
                    datasetVersion,
                    outputRaw,
                    rowsIn,
                    rowsOut,
                    status,
                    publishReason,
                    gateJson,
                    startedAt,
                    finishedAt,
                    config.syncSource.wireValue,
                    sourceRef
            );
            upsertDatasetVersion(
                    conn,
                    datasetName,
                    datasetVersion,
                    runId,
                    outputRaw,
                    rowsIn,
                    rowsOut,
                    qualityScore,
                    status,
                    publishStatus,
                    publishReason,
                    publishedAt,
                    gateJson,
                    startedAt,
                    finishedAt,
                    config.syncSource.wireValue,
                    sourceRef
            );

            conn.commit();
            System.out.printf(
                    Locale.ROOT,
                    "[metadata-sync] synced dataset=%s version=v%04d runId=%s rowsOut=%d%n",
                    datasetName,
                    datasetVersion,
                    runId,
                    rowsOut
            );
        } catch (Exception e) {
            System.out.println("[metadata-sync] skipped: " + safe(e.getMessage()));
        }
    }

    private static synchronized void ensureSchema(Connection conn, Config config) throws Exception {
        if (SCHEMA_READY.get()) {
            return;
        }
        if (config.flywayEnabled) {
            try {
                Flyway flyway = Flyway.configure()
                        .dataSource(config.jdbcUrl, config.username, config.password)
                        .locations("classpath:db/migration")
                        .validateOnMigrate(config.flywayValidateOnMigrate)
                        .baselineOnMigrate(config.flywayBaselineOnMigrate)
                        .load();
                flyway.migrate();
                SCHEMA_READY.set(true);
                return;
            } catch (Exception e) {
                if (!config.autoCreate) {
                    throw e;
                }
            }
        }
        if (!config.autoCreate) {
            throw new IllegalStateException("metadata schema is missing and auto-create is disabled");
        }
        runAutoCreateFallback(conn);
        SCHEMA_READY.set(true);
    }

    private static void runAutoCreateFallback(Connection conn) throws Exception {
        try (PreparedStatement ignored0 = conn.prepareStatement(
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
            ignored0.execute();
        }
        try (PreparedStatement ignored1 = conn.prepareStatement(
                "create unique index if not exists ux_crawl_run_dataset_version "
                        + "on crawl_run(dataset_name, dataset_version)"
        )) {
            ignored1.execute();
        }
        try (PreparedStatement ignored2 = conn.prepareStatement(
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
            ignored2.execute();
        }
        try (PreparedStatement ignored3 = conn.prepareStatement(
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
            ignored3.execute();
        }
        try (PreparedStatement ignored3a = conn.prepareStatement(
                "alter table dataset_version add column if not exists source varchar(32) not null default 'CRAWLER_RUN'"
        )) {
            ignored3a.execute();
        }
        try (PreparedStatement ignored3b = conn.prepareStatement(
                "alter table dataset_version add column if not exists source_ref text null"
        )) {
            ignored3b.execute();
        }
        try (PreparedStatement ignored4 = conn.prepareStatement(
                "create index if not exists ix_dataset_version_dataset "
                        + "on dataset_version(dataset_name, dataset_version desc)"
        )) {
            ignored4.execute();
        }
        try (PreparedStatement ignored4a = conn.prepareStatement(
                "create index if not exists ix_dataset_version_source "
                        + "on dataset_version(source, dataset_name, dataset_version desc)"
        )) {
            ignored4a.execute();
        }
    }

    private static Connection openConnection(Config config) throws Exception {
        if (config.username.isBlank()) {
            return DriverManager.getConnection(config.jdbcUrl);
        }
        return DriverManager.getConnection(config.jdbcUrl, config.username, config.password);
    }

    private static UUID resolveRunId(Connection conn, String datasetName, int datasetVersion) throws Exception {
        UUID existing = findRunId(conn, "select run_id from dataset_version where dataset_name = ? and dataset_version = ? limit 1", datasetName, datasetVersion);
        if (existing != null) {
            return existing;
        }
        existing = findRunId(conn, "select run_id from crawl_run where dataset_name = ? and dataset_version = ? limit 1", datasetName, datasetVersion);
        if (existing != null) {
            return existing;
        }
        String token = "dataset-pipeline:" + datasetName + ":" + datasetVersion;
        return UUID.nameUUIDFromBytes(token.getBytes(StandardCharsets.UTF_8));
    }

    private static UUID findRunId(Connection conn, String sql, String datasetName, int datasetVersion) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setInt(2, datasetVersion);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Object raw = rs.getObject(1);
                if (raw instanceof UUID uuid) {
                    return uuid;
                }
                if (raw == null) {
                    return null;
                }
                return UUID.fromString(raw.toString());
            }
        }
    }

    private static void upsertDataset(
            Connection conn,
            String datasetName,
            double qualityScore,
            int datasetVersion,
            boolean published,
            Timestamp finishedAt
    ) throws Exception {
        String sql = "insert into dataset (dataset_name, owner, visibility, last_update, latest_version, latest_published_version, quality_score, created_at, updated_at) "
                + "values (?, ?, ?, ?, ?, ?, ?, now(), now()) "
                + "on conflict (dataset_name) do update set "
                + "last_update = excluded.last_update, "
                + "latest_version = greatest(dataset.latest_version, excluded.latest_version), "
                + "latest_published_version = greatest(dataset.latest_published_version, excluded.latest_published_version), "
                + "quality_score = excluded.quality_score, "
                + "updated_at = now()";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setString(2, "pipeline");
            ps.setString(3, "private");
            ps.setTimestamp(4, finishedAt);
            ps.setInt(5, datasetVersion);
            ps.setInt(6, published ? datasetVersion : 0);
            if (Double.isFinite(qualityScore)) {
                ps.setDouble(7, qualityScore);
            } else {
                ps.setNull(7, java.sql.Types.DOUBLE);
            }
            ps.executeUpdate();
        }
    }

    private static void upsertCrawlRun(
            Connection conn,
            UUID runId,
            String datasetName,
            int datasetVersion,
            String outputPath,
            long rowsIn,
            long rowsOut,
            String status,
            String statusReason,
            String gateJson,
            Timestamp startedAt,
            Timestamp finishedAt,
            String source,
            String sourceRef
    ) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("source", source);
        request.put("sourceRef", sourceRef);
        request.put("syncEngine", "DatasetPipelineRunner");
        request.put("datasetName", datasetName);
        request.put("datasetVersion", datasetVersion);
        request.put("outputPath", outputPath);
        String requestJson = writeJson(request);
        String sql = "insert into crawl_run (run_id, dataset_name, dataset_version, request_json, status, started_at, finished_at, output_path, pages_fetched, chunks_written, error, stats_json) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "on conflict (run_id) do update set "
                + "dataset_name = excluded.dataset_name, "
                + "dataset_version = excluded.dataset_version, "
                + "request_json = excluded.request_json, "
                + "status = excluded.status, "
                + "started_at = excluded.started_at, "
                + "finished_at = excluded.finished_at, "
                + "output_path = excluded.output_path, "
                + "pages_fetched = excluded.pages_fetched, "
                + "chunks_written = excluded.chunks_written, "
                + "error = excluded.error, "
                + "stats_json = excluded.stats_json";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, runId);
            ps.setString(2, datasetName);
            ps.setInt(3, datasetVersion);
            ps.setString(4, requestJson);
            ps.setString(5, status);
            ps.setTimestamp(6, startedAt);
            ps.setTimestamp(7, finishedAt);
            ps.setString(8, outputPath);
            ps.setInt(9, toInt(rowsIn));
            ps.setInt(10, toInt(rowsOut));
            ps.setString(11, safe(statusReason).isBlank() ? null : statusReason);
            ps.setString(12, gateJson);
            ps.executeUpdate();
        }
    }

    private static void upsertDatasetVersion(
            Connection conn,
            String datasetName,
            int datasetVersion,
            UUID runId,
            String outputPath,
            long rowsIn,
            long rowsOut,
            double qualityScore,
            String status,
            String publishStatus,
            String publishReason,
            Timestamp publishedAt,
            String gateJson,
            Timestamp startedAt,
            Timestamp finishedAt,
            String source,
            String sourceRef
    ) throws Exception {
        String sql = "insert into dataset_version (dataset_name, dataset_version, run_id, status, output_path, pages_fetched, chunks_written, quality_score, publish_status, publish_reason, published_at, quality_gate_json, started_at, finished_at, source, source_ref) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "on conflict (dataset_name, dataset_version) do update set "
                + "run_id = excluded.run_id, "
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
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, datasetName);
            ps.setInt(2, datasetVersion);
            ps.setObject(3, runId);
            ps.setString(4, status);
            ps.setString(5, outputPath);
            ps.setInt(6, toInt(rowsIn));
            ps.setInt(7, toInt(rowsOut));
            if (Double.isFinite(qualityScore)) {
                ps.setDouble(8, qualityScore);
            } else {
                ps.setNull(8, java.sql.Types.DOUBLE);
            }
            ps.setString(9, publishStatus);
            ps.setString(10, safe(publishReason).isBlank() ? null : publishReason);
            ps.setTimestamp(11, publishedAt);
            ps.setString(12, gateJson);
            ps.setTimestamp(13, startedAt);
            ps.setTimestamp(14, finishedAt);
            ps.setString(15, source);
            ps.setString(16, sourceRef);
            ps.executeUpdate();
        }
    }

    private static String deriveDatasetName(String outputRaw, Path outputPath) {
        String fileName = outputPath != null && outputPath.getFileName() != null
                ? outputPath.getFileName().toString()
                : "";
        if (fileName.isBlank() && outputRaw != null && !outputRaw.isBlank()) {
            Path parsed = Path.of(outputRaw);
            fileName = parsed.getFileName() == null ? outputRaw : parsed.getFileName().toString();
        }
        Matcher matcher = DATASET_FILE_PATTERN.matcher(fileName);
        if (matcher.matches()) {
            return sanitizeDatasetName(matcher.group(1));
        }
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".jsonl")) {
            return sanitizeDatasetName(fileName.substring(0, fileName.length() - ".jsonl".length()));
        }
        return sanitizeDatasetName(fileName.isBlank() ? "dataset" : fileName);
    }

    private static String sanitizeDatasetName(String input) {
        String normalized = safe(input).trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\-_]+", "-");
        normalized = normalized.replaceAll("-{2,}", "-").replaceAll("^-+", "").replaceAll("-+$", "");
        return normalized.isBlank() ? "dataset" : normalized;
    }

    private static double readQualityScore(DatasetQualityGate.Result gate, Map<String, Object> manifest) {
        if (gate != null && gate.metrics() != null) {
            Object raw = gate.metrics().get("averageQualityScore");
            if (raw instanceof Number n) {
                return n.doubleValue();
            }
        }
        Object metrics = objectAt(manifest, "gate", "metrics");
        if (metrics instanceof Map<?, ?> map) {
            Object raw = map.get("averageQualityScore");
            if (raw instanceof Number n) {
                return n.doubleValue();
            }
        }
        return Double.NaN;
    }

    private static int toInt(long value) {
        if (value <= 0L) {
            return 0;
        }
        if (value >= Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) value;
    }

    private static boolean hasDatasetArtifact(Path outputPath, String outputRaw) {
        if (outputPath != null && Files.isRegularFile(outputPath)) {
            return true;
        }
        try {
            Path parsed = Path.of(safe(outputRaw));
            return Files.isRegularFile(parsed);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String inferManifestPath(Path outputPath) {
        if (outputPath == null || outputPath.getFileName() == null) {
            return "";
        }
        String fileName = outputPath.getFileName().toString();
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".jsonl")) {
            return "";
        }
        String stem = fileName.substring(0, fileName.length() - ".jsonl".length());
        return outputPath.resolveSibling(stem + ".manifest.json").toString();
    }

    private static String resolveSyncStatus(boolean gatePassed, boolean artifactsPresent) {
        if (gatePassed && artifactsPresent) {
            return "COMPLETED";
        }
        if (gatePassed) {
            return "READY_WITH_MISSING_ARTIFACTS";
        }
        return artifactsPresent ? "FAILED" : "INCOMPLETE";
    }

    private static String resolvePublishStatus(boolean gatePassed, boolean artifactsPresent) {
        return gatePassed && artifactsPresent ? "PUBLISHED" : "BLOCKED";
    }

    private static String resolvePublishReason(boolean gatePassed, boolean artifactsPresent, String gateFailures) {
        String gateReason = firstNonBlank(gateFailures, "quality gate failed");
        if (gatePassed && artifactsPresent) {
            return "";
        }
        if (gatePassed) {
            return "dataset artifact missing";
        }
        if (artifactsPresent) {
            return gateReason;
        }
        return "dataset artifact missing; " + gateReason;
    }

    private static Timestamp parseTimestamp(String iso, Instant fallback) {
        try {
            return Timestamp.from(Instant.parse(iso));
        } catch (Exception ignored) {
            return Timestamp.from(fallback == null ? Instant.now() : fallback);
        }
    }

    private static String writeJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private static Object objectAt(Map<String, Object> root, String... path) {
        Object current = root;
        for (String key : path) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = ((Map<String, Object>) map).get(key);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    private static Map<String, Object> safeObjectAt(Map<String, Object> root, String... path) {
        Object value = objectAt(root, path);
        if (value instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> typed = (Map<String, Object>) map;
            return typed;
        }
        return Map.of();
    }

    private static String stringAt(Map<String, Object> root, String... path) {
        Object value = objectAt(root, path);
        if (value == null) {
            return "";
        }
        return value.toString();
    }

    private static int intAt(Map<String, Object> root, String key, int fallback) {
        Object value = objectAt(root, key);
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(safe(value == null ? null : value.toString()).trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static long longAt(Map<String, Object> root, String... path) {
        Object value = objectAt(root, path);
        if (value instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(safe(value == null ? null : value.toString()).trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    private static boolean boolAt(Map<String, Object> root, boolean fallback, String... path) {
        Object value = objectAt(root, path);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value == null) {
            return fallback;
        }
        String text = value.toString().trim();
        if ("true".equalsIgnoreCase(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text)) {
            return false;
        }
        return fallback;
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

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private enum SyncSource {
        PIPELINE_SYNC("PIPELINE_SYNC"),
        MANIFEST_IMPORT("MANIFEST_IMPORT"),
        CI_SYNC("CI_SYNC");

        private final String wireValue;

        SyncSource(String wireValue) {
            this.wireValue = wireValue;
        }

        private static SyncSource fromRaw(String raw) {
            String normalized = safe(raw).trim().toUpperCase(Locale.ROOT);
            return switch (normalized) {
                case "MANIFEST_IMPORT" -> MANIFEST_IMPORT;
                case "CI_SYNC" -> CI_SYNC;
                default -> PIPELINE_SYNC;
            };
        }
    }

    private record Config(
            boolean enabled,
            String jdbcUrl,
            String username,
            String password,
            boolean flywayEnabled,
            boolean flywayValidateOnMigrate,
            boolean flywayBaselineOnMigrate,
            boolean autoCreate,
            SyncSource syncSource
    ) {
        private static Config fromRuntime() {
            boolean enabled = Boolean.parseBoolean(firstNonBlank(
                    System.getProperty("crawler.metadata.enabled"),
                    System.getenv("CRAWLER_METADATA_ENABLED"),
                    "false"
            ));
            String jdbcUrl = firstNonBlank(
                    System.getProperty("crawler.metadata.jdbc-url"),
                    System.getenv("CRAWLER_METADATA_JDBC_URL")
            );
            String username = firstNonBlank(
                    System.getProperty("crawler.metadata.username"),
                    System.getenv("CRAWLER_METADATA_USERNAME")
            );
            String password = firstNonBlank(
                    System.getProperty("crawler.metadata.password"),
                    System.getenv("CRAWLER_METADATA_PASSWORD")
            );
            boolean flywayEnabled = Boolean.parseBoolean(firstNonBlank(
                    System.getProperty("crawler.metadata.flyway-enabled"),
                    System.getenv("CRAWLER_METADATA_FLYWAY_ENABLED"),
                    "true"
            ));
            boolean flywayValidateOnMigrate = Boolean.parseBoolean(firstNonBlank(
                    System.getProperty("crawler.metadata.flyway.validate-on-migrate"),
                    System.getenv("CRAWLER_METADATA_FLYWAY_VALIDATE_ON_MIGRATE"),
                    "true"
            ));
            boolean flywayBaselineOnMigrate = Boolean.parseBoolean(firstNonBlank(
                    System.getProperty("crawler.metadata.flyway.baseline-on-migrate"),
                    System.getenv("CRAWLER_METADATA_FLYWAY_BASELINE_ON_MIGRATE"),
                    "true"
            ));
            boolean autoCreate = Boolean.parseBoolean(firstNonBlank(
                    System.getProperty("crawler.metadata.auto-create"),
                    System.getenv("CRAWLER_METADATA_AUTO_CREATE"),
                    "true"
            ));
            String configuredSyncSource = firstNonBlank(
                    System.getProperty("crawler.metadata.sync-source"),
                    System.getenv("CRAWLER_METADATA_SYNC_SOURCE")
            );
            SyncSource syncSource = configuredSyncSource.isBlank()
                    ? (Boolean.parseBoolean(firstNonBlank(System.getenv("CI"), "false"))
                    ? SyncSource.CI_SYNC
                    : SyncSource.PIPELINE_SYNC)
                    : SyncSource.fromRaw(configuredSyncSource);
            return new Config(
                    enabled,
                    jdbcUrl,
                    username,
                    password,
                    flywayEnabled,
                    flywayValidateOnMigrate,
                    flywayBaselineOnMigrate,
                    autoCreate,
                    syncSource
            );
        }
    }
}
