package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationQualityGateReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class NormalizationRunMetadataService {
    private final boolean metadataEnabled;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean flywayEnabled;
    private final boolean flywayValidateOnMigrate;
    private final boolean flywayBaselineOnMigrate;
    private final boolean autoCreate;
    private final AtomicBoolean schemaReady = new AtomicBoolean(false);
    private final ObjectMapper mapper = new ObjectMapper();

    public NormalizationRunMetadataService(
            @Value("${crawler.metadata.enabled:false}") boolean metadataEnabled,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password,
            @Value("${crawler.metadata.flyway-enabled:true}") boolean flywayEnabled,
            @Value("${crawler.metadata.flyway.validate-on-migrate:true}") boolean flywayValidateOnMigrate,
            @Value("${crawler.metadata.flyway.baseline-on-migrate:true}") boolean flywayBaselineOnMigrate,
            @Value("${crawler.metadata.auto-create:${crawler.metadata.auto-create-tables:false}}") boolean autoCreate
    ) {
        this.metadataEnabled = metadataEnabled;
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;
        this.flywayEnabled = flywayEnabled;
        this.flywayValidateOnMigrate = flywayValidateOnMigrate;
        this.flywayBaselineOnMigrate = flywayBaselineOnMigrate;
        this.autoCreate = autoCreate;
    }

    public boolean enabled() {
        return metadataEnabled;
    }

    public boolean persist(
            String normalizationRunId,
            String sourceRunId,
            String profile,
            List<String> extractors,
            String status,
            int sampleSize,
            int inputCount,
            String artifactPath,
            String artifactSha256,
            NormalizationResult result,
            NormalizationQualityGateReport qualityGate,
            Instant startedAt,
            Instant finishedAt
    ) {
        if (!metadataEnabled || result == null || qualityGate == null) {
            return false;
        }
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            return false;
        }

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "insert into normalization_run ("
                    + "normalization_run_id, source_run_id, profile, extractors_json, status, "
                    + "sample_size, input_count, entities_count, relations_count, merges_count, "
                    + "duplicates_skipped, rejected_by_validators, validations_total, average_confidence, "
                    + "quality_score, quality_gate_passed, quality_gate_json, manifest_json, report_json, "
                    + "artifact_path, artifact_sha256, notes_json, started_at, finished_at, created_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (normalization_run_id) do update set "
                    + "status = excluded.status, "
                    + "entities_count = excluded.entities_count, "
                    + "relations_count = excluded.relations_count, "
                    + "merges_count = excluded.merges_count, "
                    + "duplicates_skipped = excluded.duplicates_skipped, "
                    + "rejected_by_validators = excluded.rejected_by_validators, "
                    + "validations_total = excluded.validations_total, "
                    + "average_confidence = excluded.average_confidence, "
                    + "quality_score = excluded.quality_score, "
                    + "quality_gate_passed = excluded.quality_gate_passed, "
                    + "quality_gate_json = excluded.quality_gate_json, "
                    + "manifest_json = excluded.manifest_json, "
                    + "report_json = excluded.report_json, "
                    + "artifact_path = excluded.artifact_path, "
                    + "artifact_sha256 = excluded.artifact_sha256, "
                    + "notes_json = excluded.notes_json, "
                    + "finished_at = excluded.finished_at";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, UUID.fromString(normalizeRunId(normalizationRunId)));
                UUID sourceRunUuid = parseUuid(sourceRunId);
                if (sourceRunUuid == null) {
                    ps.setNull(2, java.sql.Types.OTHER);
                } else {
                    ps.setObject(2, sourceRunUuid);
                }
                ps.setString(3, normalize(profile));
                ps.setString(4, mapper.writeValueAsString(extractors == null ? List.of() : extractors));
                ps.setString(5, normalizeStatus(status));
                ps.setInt(6, Math.max(0, sampleSize));
                ps.setInt(7, Math.max(0, inputCount));
                ps.setInt(8, result.entities().size());
                ps.setInt(9, result.relations().size());
                ps.setInt(10, result.merges().size());
                ps.setInt(11, Math.max(0, result.duplicatesSkipped()));
                ps.setInt(12, Math.max(0, result.rejectedByValidators()));
                ps.setInt(13, Math.max(0, result.validationsTotal()));
                ps.setDouble(14, clamp01(result.averageConfidence()));
                ps.setDouble(15, clamp01(qualityGate.qualityScore()));
                ps.setBoolean(16, qualityGate.passed());
                ps.setString(17, mapper.writeValueAsString(qualityGate));
                ps.setString(18, mapper.writeValueAsString(result.manifest()));
                ps.setString(19, mapper.writeValueAsString(result.report()));
                ps.setString(20, emptyToNull(artifactPath));
                ps.setString(21, emptyToNull(artifactSha256));
                ps.setString(22, mapper.writeValueAsString(result.notes()));
                ps.setTimestamp(23, Timestamp.from(startedAt == null ? Instant.now() : startedAt));
                ps.setTimestamp(24, Timestamp.from(finishedAt == null ? Instant.now() : finishedAt));
                ps.setTimestamp(25, Timestamp.from(Instant.now()));
                ps.executeUpdate();
                return true;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    private void ensureSchema(Connection conn) throws Exception {
        if (schemaReady.get()) {
            return;
        }
        if (flywayEnabled) {
            Flyway flyway = Flyway.configure()
                    .dataSource(jdbcUrl, username, password)
                    .baselineOnMigrate(flywayBaselineOnMigrate)
                    .validateOnMigrate(flywayValidateOnMigrate)
                    .load();
            flyway.migrate();
        }
        if (autoCreate) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "create table if not exists normalization_run ("
                            + "normalization_run_id uuid primary key, "
                            + "source_run_id uuid null references crawl_run(run_id) on delete set null, "
                            + "profile varchar(64) not null, "
                            + "extractors_json text null, "
                            + "status varchar(32) not null, "
                            + "sample_size integer not null default 0, "
                            + "input_count integer not null default 0, "
                            + "entities_count integer not null default 0, "
                            + "relations_count integer not null default 0, "
                            + "merges_count integer not null default 0, "
                            + "duplicates_skipped integer not null default 0, "
                            + "rejected_by_validators integer not null default 0, "
                            + "validations_total integer not null default 0, "
                            + "average_confidence double precision not null default 0, "
                            + "quality_score double precision not null default 0, "
                            + "quality_gate_passed boolean not null default false, "
                            + "quality_gate_json text null, "
                            + "manifest_json text null, "
                            + "report_json text null, "
                            + "artifact_path text null, "
                            + "artifact_sha256 varchar(64) null, "
                            + "notes_json text null, "
                            + "started_at timestamptz null, "
                            + "finished_at timestamptz null, "
                            + "created_at timestamptz not null default now()"
                            + ")"
            )) {
                ps.execute();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "create index if not exists ix_normalization_run_source on normalization_run(source_run_id, created_at desc)"
            )) {
                ps.execute();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "create index if not exists ix_normalization_run_status on normalization_run(status, created_at desc)"
            )) {
                ps.execute();
            }
        }
        schemaReady.set(true);
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    private static String normalizeRunId(String runId) {
        if (runId == null || runId.isBlank()) {
            return UUID.randomUUID().toString();
        }
        return runId.trim();
    }

    private static String normalizeStatus(String status) {
        String normalized = normalize(status);
        if (normalized.isBlank()) {
            return "UNKNOWN";
        }
        return normalized.toUpperCase(Locale.ROOT);
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, value));
    }

    private static String emptyToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (Exception ignored) {
            return null;
        }
    }
}
