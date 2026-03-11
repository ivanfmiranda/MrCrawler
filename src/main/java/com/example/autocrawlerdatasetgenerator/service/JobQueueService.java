package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlQueueRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DeadLetterJobResult;
import com.example.autocrawlerdatasetgenerator.model.ExportQueueRequest;
import com.example.autocrawlerdatasetgenerator.model.QueueJobResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import jakarta.annotation.PreDestroy;

import java.net.InetAddress;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@Service
public class JobQueueService {
    private static final String JOB_TYPE_CRAWL = "CRAWL";
    private static final String JOB_TYPE_EXPORT = "EXPORT";
    private static final String STATUS_QUEUED = "QUEUED";
    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_SUCCEEDED = "SUCCEEDED";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String STATUS_DEAD_LETTER = "DEAD_LETTER";

    private final CrawlService crawlService;
    private final DatasetExportService exportService;
    private final CrawlerMetrics metrics;
    private final ObjectMapper mapper = new ObjectMapper();

    private final boolean enabled;
    private final boolean apiEnabled;
    private final boolean workerEnabled;

    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean flywayEnabled;
    private final boolean flywayValidateOnMigrate;
    private final boolean flywayBaselineOnMigrate;
    private final boolean autoCreate;

    private final int defaultMaxAttempts;
    private final int defaultTimeoutSeconds;
    private final int maxTimeoutSeconds;
    private final long retryBaseBackoffMs;
    private final int maxJobsPerPoll;
    private final int maxRunningPerTenant;
    private final int maxQueuedPerTenant;
    private final int maxQueuedPerDataset;
    private final int workerHeartbeatStaleSeconds;
    private final int leaseSeconds;
    private final int cooperativeCancelPollMs;
    private final String workerId;
    private final AtomicBoolean schemaReady = new AtomicBoolean(false);
    private final Map<UUID, Future<String>> runningTasks = new ConcurrentHashMap<>();
    private final ExecutorService taskExecutor = Executors.newCachedThreadPool();

    public JobQueueService(
            CrawlService crawlService,
            DatasetExportService exportService,
            CrawlerMetrics metrics,
            @Value("${crawler.job-queue.enabled:true}") boolean queueEnabled,
            @Value("${crawler.metadata.enabled:false}") boolean metadataEnabled,
            @Value("${crawler.worker.role:all}") String workerRole,
            @Value("${crawler.job-queue.worker-id:}") String configuredWorkerId,
            @Value("${crawler.job-queue.default-max-attempts:3}") int defaultMaxAttempts,
            @Value("${crawler.job-queue.default-timeout-seconds:1800}") int defaultTimeoutSeconds,
            @Value("${crawler.job-queue.max-timeout-seconds:86400}") int maxTimeoutSeconds,
            @Value("${crawler.job-queue.retry-base-backoff-ms:10000}") long retryBaseBackoffMs,
            @Value("${crawler.job-queue.max-jobs-per-poll:2}") int maxJobsPerPoll,
            @Value("${crawler.job-queue.max-running-per-tenant:2}") int maxRunningPerTenant,
            @Value("${crawler.job-queue.max-queued-per-tenant:200}") int maxQueuedPerTenant,
            @Value("${crawler.job-queue.max-queued-per-dataset:100}") int maxQueuedPerDataset,
            @Value("${crawler.job-queue.heartbeat-stale-seconds:120}") int workerHeartbeatStaleSeconds,
            @Value("${crawler.job-queue.lease-seconds:30}") int leaseSeconds,
            @Value("${crawler.job-queue.cooperative-cancel-poll-ms:250}") int cooperativeCancelPollMs,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password,
            @Value("${crawler.metadata.flyway-enabled:true}") boolean flywayEnabled,
            @Value("${crawler.metadata.flyway.validate-on-migrate:true}") boolean flywayValidateOnMigrate,
            @Value("${crawler.metadata.flyway.baseline-on-migrate:true}") boolean flywayBaselineOnMigrate,
            @Value("${crawler.metadata.auto-create:${crawler.metadata.auto-create-tables:false}}") boolean autoCreate
    ) {
        this.crawlService = crawlService;
        this.exportService = exportService;
        this.metrics = metrics;
        this.enabled = queueEnabled && metadataEnabled;

        String normalizedRole = workerRole == null ? "all" : workerRole.trim().toLowerCase(Locale.ROOT);
        this.apiEnabled = "all".equals(normalizedRole) || "api".equals(normalizedRole);
        this.workerEnabled = "all".equals(normalizedRole) || "worker".equals(normalizedRole);

        this.defaultMaxAttempts = Math.max(1, defaultMaxAttempts);
        this.defaultTimeoutSeconds = Math.max(30, defaultTimeoutSeconds);
        this.maxTimeoutSeconds = Math.max(this.defaultTimeoutSeconds, maxTimeoutSeconds);
        this.retryBaseBackoffMs = Math.max(1000L, retryBaseBackoffMs);
        this.maxJobsPerPoll = Math.max(1, maxJobsPerPoll);
        this.maxRunningPerTenant = Math.max(0, maxRunningPerTenant);
        this.maxQueuedPerTenant = Math.max(0, maxQueuedPerTenant);
        this.maxQueuedPerDataset = Math.max(0, maxQueuedPerDataset);
        this.workerHeartbeatStaleSeconds = Math.max(30, workerHeartbeatStaleSeconds);
        this.leaseSeconds = Math.max(10, leaseSeconds);
        this.cooperativeCancelPollMs = Math.max(50, cooperativeCancelPollMs);

        String computedWorkerId = configuredWorkerId == null ? "" : configuredWorkerId.trim();
        if (computedWorkerId.isBlank()) {
            try {
                computedWorkerId = InetAddress.getLocalHost().getHostName() + "-" + UUID.randomUUID().toString().substring(0, 8);
            } catch (Exception ignored) {
                computedWorkerId = "worker-" + UUID.randomUUID().toString().substring(0, 8);
            }
        }
        this.workerId = computedWorkerId;

        this.jdbcUrl = jdbcUrl == null ? "" : jdbcUrl;
        this.username = username == null ? "" : username;
        this.password = password == null ? "" : password;
        this.flywayEnabled = flywayEnabled;
        this.flywayValidateOnMigrate = flywayValidateOnMigrate;
        this.flywayBaselineOnMigrate = flywayBaselineOnMigrate;
        this.autoCreate = autoCreate;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isApiEnabled() {
        return enabled && apiEnabled;
    }

    public boolean isWorkerEnabled() {
        return enabled && workerEnabled;
    }

    public QueueJobResult enqueueCrawl(CrawlQueueRequest request) {
        requireApiEnabled();
        if (request == null || request.getRequest() == null) {
            throw new IllegalArgumentException("request is required.");
        }
        UUID tenantUuid = parseTenantId(request.getTenantId());
        int maxAttempts = resolveMaxAttempts(request.getMaxAttempts());
        int timeoutSeconds = resolveTimeoutSeconds(request.getTimeoutSeconds());
        String payload;
        try {
            payload = mapper.writeValueAsString(request);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid crawl queue payload.");
        }
        return insertJob(
                JOB_TYPE_CRAWL,
                normalizeJobKey(request.getJobKey()),
                tenantUuid,
                resolveDatasetNameForCrawl(request.getRequest()),
                payload,
                maxAttempts,
                timeoutSeconds
        );
    }

    public QueueJobResult enqueueExport(ExportQueueRequest request) {
        requireApiEnabled();
        if (request == null || request.getDatasetName() == null || request.getDatasetName().isBlank()) {
            throw new IllegalArgumentException("datasetName is required.");
        }
        if (request.getDatasetVersion() <= 0) {
            throw new IllegalArgumentException("datasetVersion must be positive.");
        }
        UUID tenantUuid = parseTenantId(request.getTenantId());
        int maxAttempts = resolveMaxAttempts(request.getMaxAttempts());
        int timeoutSeconds = resolveTimeoutSeconds(request.getTimeoutSeconds());
        String payload;
        try {
            payload = mapper.writeValueAsString(request);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid export queue payload.");
        }
        return insertJob(
                JOB_TYPE_EXPORT,
                normalizeJobKey(request.getJobKey()),
                tenantUuid,
                normalizeDatasetName(request.getDatasetName()),
                payload,
                maxAttempts,
                timeoutSeconds
        );
    }

    public Optional<QueueJobResult> jobById(String jobId) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID uuid = parseUuid(jobId);
        if (uuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select job_id, job_type, job_key, tenant_id, status, attempts, max_attempts, created_at, queued_at, "
                    + "started_at, timeout_at, heartbeat_at, finished_at, worker_id, error, result_json "
                    + "from job_queue where job_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapQueueJob(rs));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public List<QueueJobResult> listJobs(String status, int limit, String tenantId) {
        if (!enabled) {
            return List.of();
        }
        String normalizedStatus = normalizeStatus(status);
        UUID tenantUuid = parseUuidOptional(tenantId);
        int boundedLimit = Math.min(500, Math.max(1, limit));

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            StringBuilder sql = new StringBuilder("select job_id, job_type, job_key, tenant_id, status, attempts, max_attempts, ")
                    .append("created_at, queued_at, started_at, timeout_at, heartbeat_at, finished_at, worker_id, error, result_json ")
                    .append("from job_queue where 1=1 ");
            List<Object> params = new ArrayList<>();
            if (normalizedStatus != null) {
                sql.append("and status = ? ");
                params.add(normalizedStatus);
            }
            if (tenantUuid != null) {
                sql.append("and tenant_id = ? ");
                params.add(tenantUuid);
            }
            sql.append("order by queued_at asc, created_at asc limit ?");
            params.add(boundedLimit);

            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                for (int i = 0; i < params.size(); i++) {
                    Object value = params.get(i);
                    if (value instanceof UUID uuid) {
                        ps.setObject(i + 1, uuid);
                    } else {
                        ps.setObject(i + 1, value);
                    }
                }
                try (ResultSet rs = ps.executeQuery()) {
                    List<QueueJobResult> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(mapQueueJob(rs));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public List<DeadLetterJobResult> listDeadLetterJobs(int limit, String tenantId, String jobType) {
        if (!enabled) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(1000, limit));
        UUID tenantUuid = parseUuidOptional(tenantId);
        String normalizedType = normalizeOptional(jobType);
        if (normalizedType != null) {
            normalizedType = normalizedType.toUpperCase(Locale.ROOT);
        }

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            StringBuilder sql = new StringBuilder("select d.job_id, d.job_type, d.job_key, d.tenant_id, d.attempts, d.max_attempts, ")
                    .append("q.status, coalesce(q.error, d.last_error) as error, d.failed_at, d.requeue_count, d.last_requeue_at ")
                    .append("from job_dead_letter d join job_queue q on q.job_id = d.job_id where 1=1 ");
            List<Object> params = new ArrayList<>();
            if (tenantUuid != null) {
                sql.append("and d.tenant_id = ? ");
                params.add(tenantUuid);
            }
            if (normalizedType != null) {
                sql.append("and d.job_type = ? ");
                params.add(normalizedType);
            }
            sql.append("order by d.failed_at desc, d.job_id desc limit ?");
            params.add(safeLimit);
            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                for (int i = 0; i < params.size(); i++) {
                    ps.setObject(i + 1, params.get(i));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    List<DeadLetterJobResult> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new DeadLetterJobResult(
                                toStringSafe(rs.getObject("job_id")),
                                rs.getString("job_type"),
                                rs.getString("job_key"),
                                toNullableString(rs.getObject("tenant_id")),
                                rs.getInt("attempts"),
                                rs.getInt("max_attempts"),
                                rs.getString("status"),
                                rs.getString("error"),
                                toIso(rs.getTimestamp("failed_at")),
                                rs.getInt("requeue_count"),
                                toIso(rs.getTimestamp("last_requeue_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public boolean cancelJob(String jobId) {
        if (!enabled) {
            return false;
        }
        UUID uuid = parseUuid(jobId);
        if (uuid == null) {
            return false;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update job_queue set status = ?, finished_at = coalesce(finished_at, ?), heartbeat_at = ?, locked_until = null, "
                    + "error = coalesce(error, ?) where job_id = ? and status in (?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                Instant now = Instant.now();
                ps.setString(1, STATUS_CANCELLED);
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setString(4, "Cancelled by user.");
                ps.setObject(5, uuid);
                ps.setString(6, STATUS_QUEUED);
                ps.setString(7, STATUS_RUNNING);
                int updated = ps.executeUpdate();
                if (updated > 0) {
                    metrics.incrementCounter("crawler.job-queue.cancel.total");
                    Future<String> running = runningTasks.get(uuid);
                    if (running != null) {
                        running.cancel(true);
                    }
                }
                return updated > 0;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    public boolean requeueJob(String jobId) {
        if (!enabled) {
            return false;
        }
        UUID uuid = parseUuid(jobId);
        if (uuid == null) {
            return false;
        }
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update job_queue set status = ?, attempts = 0, queued_at = ?, started_at = null, timeout_at = null, "
                    + "heartbeat_at = ?, finished_at = null, worker_id = null, error = null, result_json = null, locked_until = null "
                    + "where job_id = ? and status in (?, ?)";
            boolean requeued;
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, STATUS_QUEUED);
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setObject(4, uuid);
                ps.setString(5, STATUS_DEAD_LETTER);
                ps.setString(6, STATUS_FAILED);
                requeued = ps.executeUpdate() > 0;
            }
            if (!requeued) {
                return false;
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "update job_dead_letter set requeue_count = requeue_count + 1, last_requeue_at = ?, updated_at = ? where job_id = ?"
            )) {
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setObject(3, uuid);
                ps.executeUpdate();
            }
            metrics.incrementCounter("crawler.job-queue.requeue.manual.total");
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public int processBatchOnce() {
        if (!isWorkerEnabled()) {
            return 0;
        }
        recoverStaleRunningJobs();
        int processed = 0;
        for (int i = 0; i < maxJobsPerPoll; i++) {
            boolean ok = processOneInternal();
            if (!ok) {
                break;
            }
            processed++;
        }
        return processed;
    }

    @Scheduled(fixedDelayString = "${crawler.job-queue.poll-interval-ms:2000}")
    public void scheduledWorker() {
        processBatchOnce();
    }

    public QueueWorkerHealth workerHealth() {
        if (!enabled) {
            return new QueueWorkerHealth(false, false, workerId, 0, 0, 0, 0, 0, 0);
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            long queued = countByStatus(conn, STATUS_QUEUED);
            long running = countByStatus(conn, STATUS_RUNNING);
            long succeeded = countByStatus(conn, STATUS_SUCCEEDED);
            long failed = countByStatus(conn, STATUS_FAILED);
            long cancelled = countByStatus(conn, STATUS_CANCELLED);
            long deadLetter = countByStatus(conn, STATUS_DEAD_LETTER);
            return new QueueWorkerHealth(apiEnabled, workerEnabled, workerId, queued, running, succeeded, failed, cancelled, deadLetter);
        } catch (Exception ignored) {
            return new QueueWorkerHealth(apiEnabled, workerEnabled, workerId, 0, 0, 0, 0, 0, 0);
        }
    }

    private QueueJobResult insertJob(
            String jobType,
            String jobKey,
            UUID tenantUuid,
            String datasetName,
            String payload,
            int maxAttempts,
            int timeoutSeconds
    ) {
        Instant now = Instant.now();
        UUID jobId = UUID.randomUUID();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            verifyTenantExists(conn, tenantUuid);
            if (jobKey != null) {
                Optional<QueueJobResult> existing = findByTypeAndKey(conn, jobType, jobKey);
                if (existing.isPresent()) {
                    QueueJobResult value = existing.get();
                    if (STATUS_QUEUED.equals(value.status())
                            || STATUS_RUNNING.equals(value.status())
                            || STATUS_SUCCEEDED.equals(value.status())) {
                        metrics.incrementCounter("crawler.job-queue.idempotent.hit.total");
                        return value;
                    }
                }
            }
            enforceQueueLimits(conn, tenantUuid, datasetName);
            String sql = "insert into job_queue ("
                    + "job_id, job_type, job_key, tenant_id, dataset_name, status, payload_json, result_json, error, "
                    + "max_attempts, attempts, created_at, queued_at, started_at, timeout_at, heartbeat_at, finished_at, worker_id"
                    + ") values (?, ?, ?, ?, ?, ?, ?, null, null, ?, 0, ?, ?, null, ?, null, null, null)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, jobId);
                ps.setString(2, jobType);
                ps.setString(3, jobKey);
                if (tenantUuid == null) {
                    ps.setNull(4, java.sql.Types.OTHER);
                } else {
                    ps.setObject(4, tenantUuid);
                }
                ps.setString(5, datasetName);
                ps.setString(6, STATUS_QUEUED);
                ps.setString(7, payload);
                ps.setInt(8, maxAttempts);
                ps.setTimestamp(9, Timestamp.from(now));
                ps.setTimestamp(10, Timestamp.from(now));
                ps.setTimestamp(11, Timestamp.from(now.plusSeconds(timeoutSeconds)));
                ps.executeUpdate();
            }
            metrics.incrementCounter("crawler.job-queue.enqueued.total");
            return new QueueJobResult(
                    jobId.toString(),
                    jobType,
                    jobKey,
                    tenantUuid == null ? null : tenantUuid.toString(),
                    STATUS_QUEUED,
                    0,
                    maxAttempts,
                    now.toString(),
                    now.toString(),
                    null,
                    now.plusSeconds(timeoutSeconds).toString(),
                    null,
                    null,
                    null,
                    null,
                    null
            );
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            if (jobKey != null) {
                try (Connection conn = openConnection()) {
                    ensureSchema(conn);
                    Optional<QueueJobResult> existing = findByTypeAndKey(conn, jobType, jobKey);
                    if (existing.isPresent()) {
                        metrics.incrementCounter("crawler.job-queue.idempotent.hit.total");
                        return existing.get();
                    }
                } catch (Exception ignored) {
                }
            }
            throw new IllegalStateException("Failed to enqueue job: " + e.getMessage(), e);
        }
    }

    private boolean processOneInternal() {
        if (!enabled || !workerEnabled) {
            return false;
        }
        ClaimedJob claimed;
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);
            claimed = claimNext(conn);
            if (claimed == null) {
                conn.rollback();
                return false;
            }
            conn.commit();
        } catch (Exception e) {
            metrics.incrementCounter("crawler.job-queue.claim.failed.total");
            return false;
        }

        metrics.incrementCounter("crawler.job-queue.claimed.total");
        Future<String> running = taskExecutor.submit(() -> executeJob(claimed));
        runningTasks.put(claimed.jobId(), running);
        try {
            String resultJson = waitCooperative(claimed, running);
            markSucceeded(claimed.jobId(), claimed.workerId(), resultJson);
            metrics.incrementCounter("crawler.job-queue.succeeded.total");
        } catch (Exception e) {
            String error = safeError(e.getMessage());
            if ("Job cancelled.".equalsIgnoreCase(error)) {
                metrics.incrementCounter("crawler.job-queue.cancelled.running.total");
            } else if ("Job lease lost.".equalsIgnoreCase(error)) {
                metrics.incrementCounter("crawler.job-queue.lease.lost.total");
            } else if ("Job timeout exceeded.".equalsIgnoreCase(error) && maybeRequeue(claimed, error)) {
                metrics.incrementCounter("crawler.job-queue.requeued.total");
            } else if (!"Job cancelled.".equalsIgnoreCase(error) && maybeRequeue(claimed, error)) {
                metrics.incrementCounter("crawler.job-queue.requeued.total");
            } else {
                if (isCancelled(claimed.jobId())) {
                    metrics.incrementCounter("crawler.job-queue.cancelled.running.total");
                } else {
                    if (markDeadLetter(claimed, error)) {
                        metrics.incrementCounter("crawler.job-queue.dead-letter.total");
                    } else {
                        markFailed(claimed.jobId(), claimed.workerId(), error);
                        metrics.incrementCounter("crawler.job-queue.failed.total");
                    }
                }
            }
        } finally {
            runningTasks.remove(claimed.jobId());
            running.cancel(true);
        }
        return true;
    }

    private ClaimedJob claimNext(Connection conn) throws Exception {
        Instant now = Instant.now();
        StringBuilder select = new StringBuilder()
                .append("select jq.job_id, jq.job_type, jq.tenant_id, jq.payload_json, jq.attempts, jq.max_attempts, jq.status ")
                .append("from job_queue jq ")
                .append("where jq.status = ? and jq.queued_at <= ? and jq.attempts < jq.max_attempts ")
                .append("and (jq.locked_until is null or jq.locked_until <= ?) ");
        if (maxRunningPerTenant > 0) {
            select.append("and (jq.tenant_id is null or (")
                    .append("select count(*) from job_queue r ")
                    .append("where r.status = ? and r.tenant_id = jq.tenant_id")
                    .append(") < ?) ");
        }
        select.append("order by jq.queued_at asc, jq.created_at asc for update skip locked limit 1");
        try (PreparedStatement ps = conn.prepareStatement(select.toString())) {
            int index = 1;
            ps.setString(index++, STATUS_QUEUED);
            ps.setTimestamp(index++, Timestamp.from(now));
            ps.setTimestamp(index++, Timestamp.from(now));
            if (maxRunningPerTenant > 0) {
                ps.setString(index++, STATUS_RUNNING);
                ps.setInt(index, maxRunningPerTenant);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                UUID jobId = (UUID) rs.getObject("job_id");
                String jobType = rs.getString("job_type");
                UUID tenantId = (UUID) rs.getObject("tenant_id");
                String payloadJson = rs.getString("payload_json");
                int attempts = rs.getInt("attempts");
                int maxAttempts = Math.max(1, rs.getInt("max_attempts"));
                int timeoutSeconds = resolveTimeoutSeconds(jobType, payloadJson);
                Instant timeoutAt = now.plusSeconds(timeoutSeconds);
                Instant lockedUntil = now.plusSeconds(leaseSeconds);

                String update = "update job_queue set status = ?, attempts = ?, started_at = coalesce(started_at, ?), "
                        + "timeout_at = ?, heartbeat_at = ?, locked_until = ?, worker_id = ? "
                        + "where job_id = ? and status = ? and (locked_until is null or locked_until <= ?)";
                try (PreparedStatement up = conn.prepareStatement(update)) {
                    up.setString(1, STATUS_RUNNING);
                    up.setInt(2, attempts + 1);
                    up.setTimestamp(3, Timestamp.from(now));
                    up.setTimestamp(4, Timestamp.from(timeoutAt));
                    up.setTimestamp(5, Timestamp.from(now));
                    up.setTimestamp(6, Timestamp.from(lockedUntil));
                    up.setString(7, workerId);
                    up.setObject(8, jobId);
                    up.setString(9, STATUS_QUEUED);
                    up.setTimestamp(10, Timestamp.from(now));
                    int updated = up.executeUpdate();
                    if (updated <= 0) {
                        return null;
                    }
                }
                return new ClaimedJob(jobId, jobType, tenantId, payloadJson, attempts + 1, maxAttempts, timeoutAt, workerId);
            }
        }
    }

    private String executeJob(ClaimedJob claimed) throws Exception {
        if (isCancelled(claimed.jobId())) {
            throw new IllegalStateException("Job cancelled.");
        }
        return switch (claimed.jobType()) {
            case JOB_TYPE_CRAWL -> executeCrawlJob(claimed);
            case JOB_TYPE_EXPORT -> executeExportJob(claimed);
            default -> throw new IllegalStateException("Unsupported job type: " + claimed.jobType());
        };
    }

    private String waitCooperative(ClaimedJob claimed, Future<String> running) throws Exception {
        while (true) {
            if (isCancelled(claimed.jobId())) {
                running.cancel(true);
                throw new IllegalStateException("Job cancelled.");
            }
            if (isLeaseLost(claimed)) {
                running.cancel(true);
                throw new IllegalStateException("Job lease lost.");
            }
            if (claimed.timeoutAt() != null && Instant.now().isAfter(claimed.timeoutAt())) {
                running.cancel(true);
                throw new IllegalStateException("Job timeout exceeded.");
            }
            if (running.isDone()) {
                try {
                    return running.get();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof Exception ex) {
                        throw ex;
                    }
                    throw new IllegalStateException(cause == null ? "Job execution failed." : cause.getMessage(), cause);
                }
            }
            touchHeartbeat(claimed);
            try {
                Thread.sleep(cooperativeCancelPollMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                running.cancel(true);
                throw new IllegalStateException("Job interrupted.");
            }
        }
    }

    private String executeCrawlJob(ClaimedJob claimed) throws Exception {
        CrawlQueueRequest payload = mapper.readValue(claimed.payloadJson(), CrawlQueueRequest.class);
        if (payload.getRequest() == null) {
            throw new IllegalArgumentException("Missing crawl request.");
        }
        CrawlRequest request = payload.getRequest();
        if (request.getMaxRuntimeSeconds() <= 0 && payload.getTimeoutSeconds() != null && payload.getTimeoutSeconds() > 0) {
            request.setMaxRuntimeSeconds(resolveTimeoutSeconds(payload.getTimeoutSeconds()));
        }
        CrawlResult result = crawlService.run(request);
        touchHeartbeat(claimed);
        if (isCancelled(claimed.jobId())) {
            throw new IllegalStateException("Job cancelled.");
        }
        if (isLeaseLost(claimed)) {
            throw new IllegalStateException("Job lease lost.");
        }
        if (!result.ok()) {
            throw new IllegalStateException(result.error() == null ? "Crawl job failed." : result.error());
        }
        return mapper.writeValueAsString(result);
    }

    private String executeExportJob(ClaimedJob claimed) throws Exception {
        ExportQueueRequest payload = mapper.readValue(claimed.payloadJson(), ExportQueueRequest.class);
        if (payload.getDatasetName() == null || payload.getDatasetName().isBlank()) {
            throw new IllegalArgumentException("Missing datasetName.");
        }
        if (payload.getDatasetVersion() <= 0) {
            throw new IllegalArgumentException("datasetVersion must be positive.");
        }
        DatasetExportFormat format = DatasetExportFormat.fromString(payload.getFormat());
        DatasetExportJobResult started = exportService.requestExport(
                payload.getDatasetName(),
                payload.getDatasetVersion(),
                format,
                payload.isForce()
        );
        DatasetExportJobResult completed = waitExportTerminal(claimed, started.exportId());
        if (!"COMPLETED".equalsIgnoreCase(completed.status())) {
            throw new IllegalStateException(completed.error() == null
                    ? ("Export did not complete: " + completed.status())
                    : completed.error());
        }
        return mapper.writeValueAsString(completed);
    }

    private DatasetExportJobResult waitExportTerminal(ClaimedJob claimed, String exportId) throws Exception {
        while (true) {
            if (isCancelled(claimed.jobId())) {
                throw new IllegalStateException("Job cancelled.");
            }
            Optional<DatasetExportJobResult> current = exportService.getExportJob(exportId);
            if (current.isEmpty()) {
                throw new IllegalStateException("Export job not found: " + exportId);
            }
            DatasetExportJobResult value = current.get();
            if (!"PENDING".equalsIgnoreCase(value.status()) && !"RUNNING".equalsIgnoreCase(value.status())) {
                return value;
            }
            if (claimed.timeoutAt() != null && Instant.now().isAfter(claimed.timeoutAt())) {
                throw new IllegalStateException("Job timeout exceeded.");
            }
            touchHeartbeat(claimed);
            try {
                Thread.sleep(cooperativeCancelPollMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Job interrupted.");
            }
        }
    }

    private void markSucceeded(UUID jobId, String ownerWorkerId, String resultJson) {
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update job_queue set status = ?, result_json = ?, error = null, "
                    + "heartbeat_at = ?, finished_at = ?, worker_id = ?, locked_until = null "
                    + "where job_id = ? and status = ? and worker_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, STATUS_SUCCEEDED);
                ps.setString(2, resultJson);
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setTimestamp(4, Timestamp.from(now));
                ps.setString(5, ownerWorkerId);
                ps.setObject(6, jobId);
                ps.setString(7, STATUS_RUNNING);
                ps.setString(8, ownerWorkerId);
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
    }

    private void markFailed(UUID jobId, String ownerWorkerId, String error) {
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update job_queue set status = ?, error = ?, heartbeat_at = ?, finished_at = ?, worker_id = ?, locked_until = null "
                    + "where job_id = ? and status = ? and worker_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, STATUS_FAILED);
                ps.setString(2, error);
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setTimestamp(4, Timestamp.from(now));
                ps.setString(5, ownerWorkerId);
                ps.setObject(6, jobId);
                ps.setString(7, STATUS_RUNNING);
                ps.setString(8, ownerWorkerId);
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
    }

    private boolean markDeadLetter(ClaimedJob claimed, String error) {
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String update = "update job_queue set status = ?, error = ?, heartbeat_at = ?, finished_at = ?, worker_id = ?, locked_until = null "
                    + "where job_id = ? and status = ? and worker_id = ? "
                    + "returning job_id, job_type, job_key, tenant_id, payload_json, attempts, max_attempts";
            UUID jobId;
            String jobType;
            String jobKey;
            UUID tenantId;
            String payloadJson;
            int attempts;
            int maxAttempts;

            try (PreparedStatement ps = conn.prepareStatement(update)) {
                ps.setString(1, STATUS_DEAD_LETTER);
                ps.setString(2, error);
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setTimestamp(4, Timestamp.from(now));
                ps.setString(5, claimed.workerId());
                ps.setObject(6, claimed.jobId());
                ps.setString(7, STATUS_RUNNING);
                ps.setString(8, claimed.workerId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return false;
                    }
                    jobId = (UUID) rs.getObject("job_id");
                    jobType = rs.getString("job_type");
                    jobKey = rs.getString("job_key");
                    tenantId = (UUID) rs.getObject("tenant_id");
                    payloadJson = rs.getString("payload_json");
                    attempts = rs.getInt("attempts");
                    maxAttempts = rs.getInt("max_attempts");
                }
            }

            String upsert = "insert into job_dead_letter ("
                    + "job_id, job_type, job_key, tenant_id, payload_json, attempts, max_attempts, last_error, failed_at, requeue_count, last_requeue_at, created_at, updated_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, null, ?, ?) "
                    + "on conflict (job_id) do update set "
                    + "job_type = excluded.job_type, "
                    + "job_key = excluded.job_key, "
                    + "tenant_id = excluded.tenant_id, "
                    + "payload_json = excluded.payload_json, "
                    + "attempts = excluded.attempts, "
                    + "max_attempts = excluded.max_attempts, "
                    + "last_error = excluded.last_error, "
                    + "failed_at = excluded.failed_at, "
                    + "updated_at = excluded.updated_at";
            try (PreparedStatement ps = conn.prepareStatement(upsert)) {
                ps.setObject(1, jobId);
                ps.setString(2, jobType);
                ps.setString(3, jobKey);
                if (tenantId == null) {
                    ps.setNull(4, java.sql.Types.OTHER);
                } else {
                    ps.setObject(4, tenantId);
                }
                ps.setString(5, payloadJson);
                ps.setInt(6, attempts);
                ps.setInt(7, Math.max(1, maxAttempts));
                ps.setString(8, error);
                ps.setTimestamp(9, Timestamp.from(now));
                ps.setTimestamp(10, Timestamp.from(now));
                ps.setTimestamp(11, Timestamp.from(now));
                ps.executeUpdate();
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean maybeRequeue(ClaimedJob claimed, String error) {
        if (claimed.attempts() >= claimed.maxAttempts()) {
            return false;
        }
        if (isCancelled(claimed.jobId())) {
            return false;
        }
        long backoffMs = retryBaseBackoffMs * Math.max(1L, claimed.attempts());
        Instant now = Instant.now();
        Instant next = now.plusMillis(backoffMs);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update job_queue set status = ?, error = ?, queued_at = ?, heartbeat_at = ?, worker_id = null, locked_until = null "
                    + "where job_id = ? and status = ? and worker_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, STATUS_QUEUED);
                ps.setString(2, error);
                ps.setTimestamp(3, Timestamp.from(next));
                ps.setTimestamp(4, Timestamp.from(now));
                ps.setObject(5, claimed.jobId());
                ps.setString(6, STATUS_RUNNING);
                ps.setString(7, claimed.workerId());
                return ps.executeUpdate() > 0;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isCancelled(UUID jobId) {
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement("select status from job_queue where job_id = ?")) {
                ps.setObject(1, jobId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return false;
                    }
                    return STATUS_CANCELLED.equalsIgnoreCase(rs.getString("status"));
                }
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isLeaseLost(ClaimedJob claimed) {
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement(
                    "select status, worker_id, locked_until from job_queue where job_id = ?")) {
                ps.setObject(1, claimed.jobId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return true;
                    }
                    String status = rs.getString("status");
                    if (!STATUS_RUNNING.equalsIgnoreCase(status)) {
                        return true;
                    }
                    String owner = rs.getString("worker_id");
                    if (owner == null || !owner.equals(claimed.workerId())) {
                        return true;
                    }
                    Timestamp lockedUntil = rs.getTimestamp("locked_until");
                    return lockedUntil == null || lockedUntil.toInstant().isBefore(Instant.now());
                }
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    private void touchHeartbeat(ClaimedJob claimed) {
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement(
                    "update job_queue set heartbeat_at = ?, locked_until = ? where job_id = ? and status = ? and worker_id = ?")) {
                Instant now = Instant.now();
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setTimestamp(2, Timestamp.from(now.plusSeconds(leaseSeconds)));
                ps.setObject(3, claimed.jobId());
                ps.setString(4, STATUS_RUNNING);
                ps.setString(5, claimed.workerId());
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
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

    private static void runAutoCreateFallback(Connection conn) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists tenant ("
                        + "tenant_id uuid primary key, "
                        + "slug varchar(64) not null unique, "
                        + "name varchar(128) not null, "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists job_queue ("
                        + "job_id uuid primary key, "
                        + "job_type varchar(32) not null, "
                        + "job_key varchar(255) null, "
                        + "tenant_id uuid null references tenant(tenant_id), "
                        + "dataset_name varchar(255) null, "
                        + "status varchar(32) not null, "
                        + "payload_json text not null, "
                        + "result_json text null, "
                        + "error text null, "
                        + "max_attempts integer not null default 3, "
                        + "attempts integer not null default 0, "
                        + "created_at timestamptz not null default now(), "
                        + "queued_at timestamptz not null default now(), "
                        + "started_at timestamptz null, "
                        + "timeout_at timestamptz null, "
                        + "heartbeat_at timestamptz null, "
                        + "locked_until timestamptz null, "
                        + "finished_at timestamptz null, "
                        + "worker_id varchar(128) null"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create index if not exists ix_job_queue_status_queued_at on job_queue(status, queued_at asc)")) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table job_queue add column if not exists job_key varchar(255) null")) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table job_queue add column if not exists dataset_name varchar(255) null")) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table job_queue add column if not exists locked_until timestamptz null")) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create unique index if not exists ux_job_queue_type_key "
                        + "on job_queue(job_type, job_key) where job_key is not null")) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create index if not exists ix_job_queue_status_locked_until on job_queue(status, locked_until)")) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create index if not exists ix_job_queue_dataset_status on job_queue(dataset_name, status, queued_at asc)")) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists job_dead_letter ("
                        + "job_id uuid primary key references job_queue(job_id) on delete cascade, "
                        + "job_type varchar(32) not null, "
                        + "job_key varchar(255) null, "
                        + "tenant_id uuid null references tenant(tenant_id), "
                        + "payload_json text not null, "
                        + "attempts integer not null, "
                        + "max_attempts integer not null, "
                        + "last_error text null, "
                        + "failed_at timestamptz not null default now(), "
                        + "requeue_count integer not null default 0, "
                        + "last_requeue_at timestamptz null, "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }
    }

    private Connection openConnection() throws Exception {
        if (!enabled) {
            throw new IllegalStateException("Job queue is disabled.");
        }
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new IllegalStateException("crawler.metadata.jdbc-url is required when job queue is enabled.");
        }
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    private void requireApiEnabled() {
        if (!enabled) {
            throw new IllegalStateException("Job queue is disabled.");
        }
        if (!apiEnabled) {
            throw new IllegalStateException("Job queue API is disabled for this service role.");
        }
    }

    private void verifyTenantExists(Connection conn, UUID tenantUuid) throws Exception {
        if (tenantUuid == null) {
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement("select 1 from tenant where tenant_id = ?")) {
            ps.setObject(1, tenantUuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("Unknown tenantId: " + tenantUuid);
                }
            }
        }
    }

    private Optional<QueueJobResult> findByTypeAndKey(Connection conn, String jobType, String jobKey) throws Exception {
        String sql = "select job_id, job_type, job_key, tenant_id, status, attempts, max_attempts, created_at, queued_at, "
                + "started_at, timeout_at, heartbeat_at, finished_at, worker_id, error, result_json "
                + "from job_queue where job_type = ? and job_key = ? order by created_at desc limit 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, jobType);
            ps.setString(2, jobKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapQueueJob(rs));
            }
        }
    }

    private void recoverStaleRunningJobs() {
        if (!enabled || !workerEnabled) {
            return;
        }
        Instant now = Instant.now();
        Instant staleBefore = now.minusSeconds(workerHeartbeatStaleSeconds);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);

            String failSql = "update job_queue set status = ?, finished_at = ?, heartbeat_at = ?, locked_until = null, "
                    + "error = coalesce(error, ?) "
                    + "where status = ? and attempts >= max_attempts and ("
                    + "(timeout_at is not null and timeout_at <= ?) "
                    + "or (heartbeat_at is not null and heartbeat_at <= ?) "
                    + "or (locked_until is not null and locked_until <= ?)"
                    + ")";
            try (PreparedStatement ps = conn.prepareStatement(failSql)) {
                ps.setString(1, STATUS_FAILED);
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setString(4, "Recovered stale running job after worker restart (max attempts reached).");
                ps.setString(5, STATUS_RUNNING);
                ps.setTimestamp(6, Timestamp.from(now));
                ps.setTimestamp(7, Timestamp.from(staleBefore));
                ps.setTimestamp(8, Timestamp.from(now));
                int updated = ps.executeUpdate();
                if (updated > 0) {
                    metrics.incrementCounter("crawler.job-queue.recovered.failed.total", updated);
                }
            }

            String requeueSql = "update job_queue set status = ?, queued_at = ?, heartbeat_at = ?, worker_id = null, locked_until = null, "
                    + "error = coalesce(error, ?) "
                    + "where status = ? and attempts < max_attempts and ("
                    + "(timeout_at is not null and timeout_at <= ?) "
                    + "or (heartbeat_at is not null and heartbeat_at <= ?) "
                    + "or (locked_until is not null and locked_until <= ?)"
                    + ")";
            try (PreparedStatement ps = conn.prepareStatement(requeueSql)) {
                ps.setString(1, STATUS_QUEUED);
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setString(4, "Recovered running job after worker restart.");
                ps.setString(5, STATUS_RUNNING);
                ps.setTimestamp(6, Timestamp.from(now));
                ps.setTimestamp(7, Timestamp.from(staleBefore));
                ps.setTimestamp(8, Timestamp.from(now));
                int updated = ps.executeUpdate();
                if (updated > 0) {
                    metrics.incrementCounter("crawler.job-queue.recovered.queued.total", updated);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private long countByStatus(Connection conn, String status) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement("select count(*) from job_queue where status = ?")) {
            ps.setString(1, status);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    private void enforceQueueLimits(Connection conn, UUID tenantUuid, String datasetName) throws Exception {
        if (maxQueuedPerTenant > 0 && tenantUuid != null) {
            String sql = "select count(*) from job_queue where tenant_id = ? and status in (?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, tenantUuid);
                ps.setString(2, STATUS_QUEUED);
                ps.setString(3, STATUS_RUNNING);
                try (ResultSet rs = ps.executeQuery()) {
                    long total = rs.next() ? rs.getLong(1) : 0L;
                    if (total >= maxQueuedPerTenant) {
                        throw new IllegalStateException("Tenant queue limit reached.");
                    }
                }
            }
        }
        if (maxQueuedPerDataset > 0 && datasetName != null && !datasetName.isBlank()) {
            String sql = "select count(*) from job_queue where dataset_name = ? and status in (?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, datasetName);
                ps.setString(2, STATUS_QUEUED);
                ps.setString(3, STATUS_RUNNING);
                try (ResultSet rs = ps.executeQuery()) {
                    long total = rs.next() ? rs.getLong(1) : 0L;
                    if (total >= maxQueuedPerDataset) {
                        throw new IllegalStateException("Dataset queue limit reached.");
                    }
                }
            }
        }
    }

    private int resolveMaxAttempts(Integer requested) {
        if (requested == null || requested <= 0) {
            return defaultMaxAttempts;
        }
        return Math.max(1, requested);
    }

    private int resolveTimeoutSeconds(Integer requested) {
        if (requested == null || requested <= 0) {
            return defaultTimeoutSeconds;
        }
        return Math.min(maxTimeoutSeconds, Math.max(30, requested));
    }

    private int resolveTimeoutSeconds(String jobType, String payloadJson) {
        try {
            if (JOB_TYPE_CRAWL.equals(jobType)) {
                CrawlQueueRequest payload = mapper.readValue(payloadJson, CrawlQueueRequest.class);
                return resolveTimeoutSeconds(payload.getTimeoutSeconds());
            }
            if (JOB_TYPE_EXPORT.equals(jobType)) {
                ExportQueueRequest payload = mapper.readValue(payloadJson, ExportQueueRequest.class);
                return resolveTimeoutSeconds(payload.getTimeoutSeconds());
            }
        } catch (Exception ignored) {
        }
        return defaultTimeoutSeconds;
    }

    private static String resolveDatasetNameForCrawl(CrawlRequest request) {
        if (request == null) {
            return null;
        }
        String datasetName = normalizeDatasetName(request.getDatasetName());
        if (datasetName != null) {
            return datasetName;
        }
        String outputPath = request.getOutputPath();
        if (outputPath == null || outputPath.isBlank()) {
            return null;
        }
        String normalized = outputPath.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        if (slash >= 0 && slash < normalized.length() - 1) {
            normalized = normalized.substring(slash + 1);
        }
        int dot = normalized.lastIndexOf('.');
        String stem = dot > 0 ? normalized.substring(0, dot) : normalized;
        return normalizeDatasetName(stem);
    }

    private static String normalizeDatasetName(String raw) {
        if (raw == null) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\-_]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+", "")
                .replaceAll("-+$", "");
        if (normalized.isBlank()) {
            return null;
        }
        if (normalized.length() > 255) {
            return normalized.substring(0, 255);
        }
        return normalized;
    }

    private static String normalizeJobKey(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isBlank()) {
            return null;
        }
        if (value.length() > 255) {
            return value.substring(0, 255);
        }
        return value;
    }

    private static UUID parseTenantId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid tenantId.");
        }
    }

    private static UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static UUID parseUuidOptional(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String normalizeOptional(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        return value.isBlank() ? null : value;
    }

    private static String normalizeStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case STATUS_QUEUED, STATUS_RUNNING, STATUS_SUCCEEDED, STATUS_FAILED, STATUS_CANCELLED, STATUS_DEAD_LETTER -> value;
            default -> null;
        };
    }

    private static QueueJobResult mapQueueJob(ResultSet rs) throws Exception {
        return new QueueJobResult(
                toStringSafe(rs.getObject("job_id")),
                rs.getString("job_type"),
                rs.getString("job_key"),
                toNullableString(rs.getObject("tenant_id")),
                rs.getString("status"),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                toIso(rs.getTimestamp("created_at")),
                toIso(rs.getTimestamp("queued_at")),
                toIso(rs.getTimestamp("started_at")),
                toIso(rs.getTimestamp("timeout_at")),
                toIso(rs.getTimestamp("heartbeat_at")),
                toIso(rs.getTimestamp("finished_at")),
                rs.getString("worker_id"),
                rs.getString("error"),
                rs.getString("result_json")
        );
    }

    private static String toIso(Timestamp value) {
        return value == null ? null : value.toInstant().toString();
    }

    private static String toStringSafe(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String toNullableString(Object value) {
        return value == null ? null : value.toString();
    }

    private static String safeError(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Job execution failed.";
        }
        String normalized = raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (normalized.length() > 1000) {
            return normalized.substring(0, 1000);
        }
        return normalized;
    }

    @PreDestroy
    void shutdown() {
        for (Future<String> running : runningTasks.values()) {
            running.cancel(true);
        }
        taskExecutor.shutdownNow();
    }

    private record ClaimedJob(
            UUID jobId,
            String jobType,
            UUID tenantId,
            String payloadJson,
            int attempts,
            int maxAttempts,
            Instant timeoutAt,
            String workerId
    ) {
    }

    public record QueueWorkerHealth(
            boolean apiEnabled,
            boolean workerEnabled,
            String workerId,
            long queued,
            long running,
            long succeeded,
            long failed,
            long cancelled,
            long deadLetter
    ) {
    }
}
