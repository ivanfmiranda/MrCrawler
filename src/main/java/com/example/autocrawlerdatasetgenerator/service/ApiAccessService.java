package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.ApiKeyCreateRequest;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyIssueResult;
import com.example.autocrawlerdatasetgenerator.model.ApiKeySummary;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyUsageRow;
import com.example.autocrawlerdatasetgenerator.model.ApiKeyUsageSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerSummary;
import com.example.autocrawlerdatasetgenerator.model.BillingCustomerUpsertRequest;
import com.example.autocrawlerdatasetgenerator.model.BillingFulfillmentStatus;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanChangeResult;
import com.example.autocrawlerdatasetgenerator.model.BillingPlanSummary;
import com.example.autocrawlerdatasetgenerator.model.PortalUsageSummary;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ApiAccessService {
    private final boolean enabled;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean flywayEnabled;
    private final boolean flywayValidateOnMigrate;
    private final boolean flywayBaselineOnMigrate;
    private final boolean autoCreate;
    private final String adminToken;
    private final int defaultGracePeriodDays;
    private final SecureRandom secureRandom = new SecureRandom();
    private final AtomicBoolean schemaReady = new AtomicBoolean(false);

    public ApiAccessService(
            @Value("${crawler.access-control.enabled:false}") boolean accessControlEnabled,
            @Value("${crawler.metadata.enabled:false}") boolean metadataEnabled,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password,
            @Value("${crawler.metadata.flyway-enabled:true}") boolean flywayEnabled,
            @Value("${crawler.metadata.flyway.validate-on-migrate:true}") boolean flywayValidateOnMigrate,
            @Value("${crawler.metadata.flyway.baseline-on-migrate:true}") boolean flywayBaselineOnMigrate,
            @Value("${crawler.metadata.auto-create:${crawler.metadata.auto-create-tables:false}}") boolean autoCreate,
            @Value("${crawler.access-control.admin-token:}") String adminToken,
            @Value("${crawler.billing.default-grace-days:3}") int defaultGracePeriodDays
    ) {
        this.enabled = accessControlEnabled && metadataEnabled;
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;
        this.flywayEnabled = flywayEnabled;
        this.flywayValidateOnMigrate = flywayValidateOnMigrate;
        this.flywayBaselineOnMigrate = flywayBaselineOnMigrate;
        this.autoCreate = autoCreate;
        this.adminToken = adminToken == null ? "" : adminToken.trim();
        this.defaultGracePeriodDays = Math.max(0, defaultGracePeriodDays);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean hasAdminTokenConfigured() {
        return !adminToken.isBlank();
    }

    public boolean isAdminTokenValid(String providedToken) {
        if (!enabled || adminToken.isBlank() || providedToken == null || providedToken.isBlank()) {
            return false;
        }
        byte[] expected = adminToken.getBytes(StandardCharsets.UTF_8);
        byte[] provided = providedToken.trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, provided);
    }

    public ApiKeyIssueResult createKey(ApiKeyCreateRequest request) {
        requireEnabled();
        if (request == null || request.getOwner() == null || request.getOwner().isBlank()) {
            throw new IllegalArgumentException("owner is required.");
        }

        String rawKey = generateRawKey();
        String keyHash = sha256(rawKey);
        String keyPrefix = prefixOf(rawKey);
        String owner = normalizeOwner(request.getOwner());
        String name = normalizeOptional(request.getName());
        String keyId = UUID.randomUUID().toString();
        Instant now = Instant.now();

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            ApiPlan requestedPlan = ApiPlan.fromString(request.getPlan());
            CustomerEntitlement entitlement = resolveOrCreateCustomerEntitlement(conn, request, owner, requestedPlan, now);
            ApiPlan plan = ApiPlan.fromString(entitlement.planId());
            QuotaPolicy policy = resolvePolicy(plan, request);

            String sql = "insert into api_key ("
                    + "key_id, key_prefix, key_hash, name, owner, customer_id, tenant_id, plan, plan_id, enabled, "
                    + "daily_request_quota, daily_search_quota, daily_export_quota, "
                    + "bytes_out_per_day, concurrent_requests, requests_per_minute, burst_capacity, "
                    + "max_results_per_request, export_allowed, created_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, UUID.fromString(keyId));
                ps.setString(2, keyPrefix);
                ps.setString(3, keyHash);
                ps.setString(4, name);
                ps.setString(5, owner);
                ps.setObject(6, entitlement.customerUuid());
                if (entitlement.tenantUuid() == null) {
                    ps.setNull(7, java.sql.Types.OTHER);
                } else {
                    ps.setObject(7, entitlement.tenantUuid());
                }
                ps.setString(8, plan.wire);
                ps.setString(9, plan.wire);
                ps.setBoolean(10, true);
                ps.setInt(11, policy.dailyRequestQuota);
                ps.setInt(12, policy.dailySearchQuota);
                ps.setInt(13, policy.dailyExportQuota);
                ps.setLong(14, policy.bytesOutPerDay);
                ps.setInt(15, policy.concurrentRequests);
                ps.setInt(16, policy.requestsPerMinute);
                ps.setInt(17, policy.burstCapacity);
                ps.setInt(18, policy.maxResultsPerRequest);
                ps.setBoolean(19, policy.exportAllowed);
                ps.setTimestamp(20, Timestamp.from(now));
                ps.executeUpdate();
            }
            conn.commit();
            return new ApiKeyIssueResult(
                    keyId,
                    keyPrefix,
                    rawKey,
                    name,
                    owner,
                    entitlement.customerUuid() == null ? "" : entitlement.customerUuid().toString(),
                    plan.wire,
                    true,
                    policy.dailyRequestQuota,
                    policy.dailySearchQuota,
                    policy.dailyExportQuota,
                    policy.bytesOutPerDay,
                    policy.concurrentRequests,
                    policy.requestsPerMinute,
                    policy.burstCapacity,
                    policy.maxResultsPerRequest,
                    policy.exportAllowed,
                    now.toString(),
                    null
            );
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create API key: " + e.getMessage(), e);
        }
    }

    public List<ApiKeySummary> listKeys(String owner) {
        if (!enabled) {
            return List.of();
        }
        String ownerFilter = normalizeOptional(owner);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = ownerFilter == null
                    ? "select key_id, key_prefix, name, owner, customer_id, coalesce(plan_id, plan) as plan_id, enabled, daily_request_quota, "
                    + "daily_search_quota, daily_export_quota, requests_per_minute, burst_capacity, "
                    + "max_results_per_request, bytes_out_per_day, concurrent_requests, export_allowed, "
                    + "created_at, rotated_at, revoked_at, last_used_at "
                    + "from api_key order by created_at desc"
                    : "select key_id, key_prefix, name, owner, customer_id, coalesce(plan_id, plan) as plan_id, enabled, daily_request_quota, "
                    + "daily_search_quota, daily_export_quota, requests_per_minute, burst_capacity, "
                    + "max_results_per_request, bytes_out_per_day, concurrent_requests, export_allowed, "
                    + "created_at, rotated_at, revoked_at, last_used_at "
                    + "from api_key where owner = ? order by created_at desc";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                if (ownerFilter != null) {
                    ps.setString(1, ownerFilter);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    List<ApiKeySummary> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(mapSummary(rs));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public Optional<ApiKeySummary> keyByIdForOwner(String owner, String keyId) {
        if (!enabled || owner == null || owner.isBlank()) {
            return Optional.empty();
        }
        UUID keyUuid = parseUuid(keyId);
        if (keyUuid == null) {
            return Optional.empty();
        }
        String normalizedOwner = normalizeOwner(owner);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select key_id, key_prefix, name, owner, customer_id, coalesce(plan_id, plan) as plan_id, enabled, "
                    + "daily_request_quota, daily_search_quota, daily_export_quota, requests_per_minute, burst_capacity, "
                    + "max_results_per_request, bytes_out_per_day, concurrent_requests, export_allowed, "
                    + "created_at, rotated_at, revoked_at, last_used_at "
                    + "from api_key where key_id = ? and owner = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, keyUuid);
                ps.setString(2, normalizedOwner);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapSummary(rs));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<ApiKeyIssueResult> rotateKey(String keyId) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID uuid = parseUuid(keyId);
        if (uuid == null) {
            return Optional.empty();
        }

        String rawKey = generateRawKey();
        String keyHash = sha256(rawKey);
        String keyPrefix = prefixOf(rawKey);
        Instant now = Instant.now();

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            String selectSql = "select name, owner, customer_id, coalesce(plan_id, plan) as plan_id, enabled, "
                    + "daily_request_quota, daily_search_quota, daily_export_quota, "
                    + "bytes_out_per_day, concurrent_requests, requests_per_minute, burst_capacity, "
                    + "max_results_per_request, export_allowed, created_at "
                    + "from api_key where key_id = ?";
            String updateSql = "update api_key set key_hash = ?, key_prefix = ?, rotated_at = ?, revoked_at = null, enabled = true "
                    + "where key_id = ?";

            ApiKeyIssueResult result;
            try (PreparedStatement select = conn.prepareStatement(selectSql)) {
                select.setObject(1, uuid);
                try (ResultSet rs = select.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return Optional.empty();
                    }

                    try (PreparedStatement update = conn.prepareStatement(updateSql)) {
                        update.setString(1, keyHash);
                        update.setString(2, keyPrefix);
                        update.setTimestamp(3, Timestamp.from(now));
                        update.setObject(4, uuid);
                        update.executeUpdate();
                    }

                    result = new ApiKeyIssueResult(
                            uuid.toString(),
                            keyPrefix,
                            rawKey,
                            rs.getString("name"),
                            rs.getString("owner"),
                            toStringSafe(rs.getObject("customer_id")),
                            rs.getString("plan_id"),
                            true,
                            rs.getInt("daily_request_quota"),
                            rs.getInt("daily_search_quota"),
                            rs.getInt("daily_export_quota"),
                            rs.getLong("bytes_out_per_day"),
                            rs.getInt("concurrent_requests"),
                            rs.getInt("requests_per_minute"),
                            rs.getInt("burst_capacity"),
                            rs.getInt("max_results_per_request"),
                            rs.getBoolean("export_allowed"),
                            toIso(rs.getTimestamp("created_at")),
                            now.toString()
                    );
                }
            }

            conn.commit();
            return Optional.of(result);
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public boolean revokeKey(String keyId) {
        if (!enabled) {
            return false;
        }
        UUID uuid = parseUuid(keyId);
        if (uuid == null) {
            return false;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update api_key set enabled = false, revoked_at = coalesce(revoked_at, ?) where key_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setTimestamp(1, Timestamp.from(Instant.now()));
                ps.setObject(2, uuid);
                return ps.executeUpdate() > 0;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    public Optional<ApiKeyAuthContext> authenticate(String rawKey) {
        if (!enabled || rawKey == null || rawKey.isBlank()) {
            return Optional.empty();
        }
        String keyHash = sha256(rawKey.trim());
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select "
                    + "k.key_id, k.owner, k.customer_id, k.tenant_id, coalesce(k.plan_id, k.plan) as plan_id, "
                    + "k.daily_request_quota, k.daily_search_quota, k.daily_export_quota, "
                    + "k.bytes_out_per_day, k.concurrent_requests, "
                    + "k.requests_per_minute, k.burst_capacity, k.max_results_per_request, k.export_allowed, "
                    + "c.subscription_status, c.current_period_end, c.grace_until "
                    + "from api_key k "
                    + "left join billing_customer c on c.customer_id = k.customer_id "
                    + "where k.key_hash = ? and k.enabled = true and k.revoked_at is null limit 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, keyHash);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    Instant now = Instant.now();
                    String status = normalizeOptional(rs.getString("subscription_status"));
                    Instant currentPeriodEnd = toInstant(rs.getTimestamp("current_period_end"));
                    Instant graceUntil = toInstant(rs.getTimestamp("grace_until"));

                    if (status != null) {
                        String s = status.toLowerCase(Locale.ROOT);
                        boolean isPastDue = "past_due".equals(s) || "unpaid".equals(s)
                                || "canceled".equals(s) || "cancelled".equals(s);
                        boolean graceExpired = graceUntil == null || now.isAfter(graceUntil);
                        if (isPastDue && graceExpired) {
                            return Optional.empty();
                        }
                    }
                    if (currentPeriodEnd != null && now.isAfter(currentPeriodEnd)) {
                        boolean graceExpired = graceUntil == null || now.isAfter(graceUntil);
                        if (graceExpired) {
                            return Optional.empty();
                        }
                    }

                    UUID keyId = (UUID) rs.getObject("key_id");
                    return Optional.of(new ApiKeyAuthContext(
                            keyId,
                            keyId.toString(),
                            rs.getString("owner"),
                            toStringSafe(rs.getObject("customer_id")),
                            toNullableString(rs.getObject("tenant_id")),
                            rs.getString("plan_id"),
                            rs.getInt("daily_request_quota"),
                            rs.getInt("daily_search_quota"),
                            rs.getInt("daily_export_quota"),
                            rs.getLong("bytes_out_per_day"),
                            rs.getInt("concurrent_requests"),
                            rs.getInt("requests_per_minute"),
                            rs.getInt("burst_capacity"),
                            rs.getInt("max_results_per_request"),
                            rs.getBoolean("export_allowed")
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<ApiKeyAuthContext> contextForOwnerKeyId(String owner, String keyId) {
        if (!enabled || owner == null || owner.isBlank()) {
            return Optional.empty();
        }
        UUID keyUuid = parseUuid(keyId);
        if (keyUuid == null) {
            return Optional.empty();
        }
        String normalizedOwner = normalizeOwner(owner);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select "
                    + "k.key_id, k.owner, k.customer_id, k.tenant_id, coalesce(k.plan_id, k.plan) as plan_id, "
                    + "k.daily_request_quota, k.daily_search_quota, k.daily_export_quota, "
                    + "k.bytes_out_per_day, k.concurrent_requests, "
                    + "k.requests_per_minute, k.burst_capacity, k.max_results_per_request, k.export_allowed, "
                    + "c.subscription_status, c.current_period_end, c.grace_until "
                    + "from api_key k "
                    + "left join billing_customer c on c.customer_id = k.customer_id "
                    + "where k.key_id = ? and k.owner = ? and k.enabled = true and k.revoked_at is null limit 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, keyUuid);
                ps.setString(2, normalizedOwner);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    Instant now = Instant.now();
                    String status = normalizeOptional(rs.getString("subscription_status"));
                    Instant currentPeriodEnd = toInstant(rs.getTimestamp("current_period_end"));
                    Instant graceUntil = toInstant(rs.getTimestamp("grace_until"));

                    if (status != null) {
                        String s = status.toLowerCase(Locale.ROOT);
                        boolean isPastDue = "past_due".equals(s) || "unpaid".equals(s)
                                || "canceled".equals(s) || "cancelled".equals(s);
                        boolean graceExpired = graceUntil == null || now.isAfter(graceUntil);
                        if (isPastDue && graceExpired) {
                            return Optional.empty();
                        }
                    }
                    if (currentPeriodEnd != null && now.isAfter(currentPeriodEnd)) {
                        boolean graceExpired = graceUntil == null || now.isAfter(graceUntil);
                        if (graceExpired) {
                            return Optional.empty();
                        }
                    }

                    UUID resolvedKeyId = (UUID) rs.getObject("key_id");
                    return Optional.of(new ApiKeyAuthContext(
                            resolvedKeyId,
                            resolvedKeyId.toString(),
                            rs.getString("owner"),
                            toStringSafe(rs.getObject("customer_id")),
                            toNullableString(rs.getObject("tenant_id")),
                            rs.getString("plan_id"),
                            rs.getInt("daily_request_quota"),
                            rs.getInt("daily_search_quota"),
                            rs.getInt("daily_export_quota"),
                            rs.getLong("bytes_out_per_day"),
                            rs.getInt("concurrent_requests"),
                            rs.getInt("requests_per_minute"),
                            rs.getInt("burst_capacity"),
                            rs.getInt("max_results_per_request"),
                            rs.getBoolean("export_allowed")
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public QuotaDecision checkQuota(ApiKeyAuthContext context, EndpointGroup endpointGroup) {
        if (!enabled || context == null) {
            return QuotaDecision.allow();
        }
        EndpointGroup group = endpointGroup == null ? EndpointGroup.DATASET : endpointGroup;

        if (group == EndpointGroup.EXPORT && !context.exportAllowed()) {
            return new QuotaDecision(false, 403, "EXPORT_NOT_ALLOWED", "Export is not allowed for this API key.");
        }

        UsageTotals totals = loadUsageTotals(context.keyId(), LocalDate.now(ZoneOffset.UTC));
        long nextTotal = totals.totalRequests() + 1L;
        if (nextTotal > Math.max(1, context.dailyRequestQuota())) {
            return new QuotaDecision(false, 429, "DAILY_REQUEST_QUOTA_EXCEEDED", "Daily request quota exceeded.");
        }
        if (group == EndpointGroup.SEARCH && (totals.searchRequests() + 1L) > Math.max(1, context.dailySearchQuota())) {
            return new QuotaDecision(false, 429, "DAILY_SEARCH_QUOTA_EXCEEDED", "Daily search quota exceeded.");
        }
        if (group == EndpointGroup.EXPORT && (totals.exportRequests() + 1L) > Math.max(0, context.dailyExportQuota())) {
            return new QuotaDecision(false, 429, "DAILY_EXPORT_QUOTA_EXCEEDED", "Daily export quota exceeded.");
        }
        if (context.bytesOutPerDay() > 0 && totals.totalBytesOut() >= context.bytesOutPerDay()) {
            return new QuotaDecision(false, 429, "DAILY_BYTES_OUT_QUOTA_EXCEEDED", "Daily bytes-out quota exceeded.");
        }
        return QuotaDecision.allow();
    }

    public void recordUsage(
            ApiKeyAuthContext context,
            EndpointGroup endpointGroup,
            long bytesOut,
            boolean exportRequested
    ) {
        if (!enabled || context == null) {
            return;
        }
        EndpointGroup group = endpointGroup == null ? EndpointGroup.DATASET : endpointGroup;
        long normalizedBytes = Math.max(0L, bytesOut);
        int exportCount = exportRequested ? 1 : 0;
        LocalDate usageDate = LocalDate.now(ZoneOffset.UTC);
        Instant now = Instant.now();

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            String usageSql = "insert into api_usage_daily ("
                    + "key_id, usage_date, endpoint_group, request_count, bytes_out, export_request_count, last_request_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (key_id, usage_date, endpoint_group) do update set "
                    + "request_count = api_usage_daily.request_count + excluded.request_count, "
                    + "bytes_out = api_usage_daily.bytes_out + excluded.bytes_out, "
                    + "export_request_count = api_usage_daily.export_request_count + excluded.export_request_count, "
                    + "last_request_at = excluded.last_request_at";
            try (PreparedStatement ps = conn.prepareStatement(usageSql)) {
                ps.setObject(1, context.keyId());
                ps.setDate(2, Date.valueOf(usageDate));
                ps.setString(3, group.wire());
                ps.setLong(4, 1L);
                ps.setLong(5, normalizedBytes);
                ps.setLong(6, exportCount);
                ps.setTimestamp(7, Timestamp.from(now));
                ps.executeUpdate();
            }

            try (PreparedStatement ps = conn.prepareStatement("update api_key set last_used_at = ? where key_id = ?")) {
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setObject(2, context.keyId());
                ps.executeUpdate();
            }

            conn.commit();
        } catch (Exception ignored) {
        }
    }

    public Optional<ApiKeyUsageSummary> usageForKey(String keyId, LocalDate usageDate) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID uuid = parseUuid(keyId);
        if (uuid == null) {
            return Optional.empty();
        }
        LocalDate targetDate = usageDate == null ? LocalDate.now(ZoneOffset.UTC) : usageDate;

        try (Connection conn = openConnection()) {
            ensureSchema(conn);

            boolean keyExists;
            try (PreparedStatement ps = conn.prepareStatement("select 1 from api_key where key_id = ?")) {
                ps.setObject(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    keyExists = rs.next();
                }
            }
            if (!keyExists) {
                return Optional.empty();
            }

            String sql = "select endpoint_group, request_count, bytes_out, export_request_count, last_request_at "
                    + "from api_usage_daily where key_id = ? and usage_date = ? order by endpoint_group asc";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, uuid);
                ps.setDate(2, Date.valueOf(targetDate));
                try (ResultSet rs = ps.executeQuery()) {
                    List<ApiKeyUsageRow> rows = new ArrayList<>();
                    long totalRequests = 0L;
                    long totalBytes = 0L;
                    long totalExports = 0L;
                    while (rs.next()) {
                        long req = rs.getLong("request_count");
                        long outBytes = rs.getLong("bytes_out");
                        long exports = rs.getLong("export_request_count");
                        rows.add(new ApiKeyUsageRow(
                                rs.getString("endpoint_group"),
                                req,
                                outBytes,
                                exports,
                                toIso(rs.getTimestamp("last_request_at"))
                        ));
                        totalRequests += req;
                        totalBytes += outBytes;
                        totalExports += exports;
                    }
                    return Optional.of(new ApiKeyUsageSummary(
                            uuid.toString(),
                            targetDate.toString(),
                            totalRequests,
                            totalBytes,
                            totalExports,
                            rows
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public PortalUsageSummary usageForOwnerToday(String owner) {
        if (!enabled || owner == null || owner.isBlank()) {
            return new PortalUsageSummary("", LocalDate.now(ZoneOffset.UTC).toString(), 0L, 0L, 0L);
        }
        String normalizedOwner = normalizeOwner(owner);
        LocalDate usageDate = LocalDate.now(ZoneOffset.UTC);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select "
                    + "coalesce(sum(u.request_count), 0) as total_requests, "
                    + "coalesce(sum(u.bytes_out), 0) as total_bytes_out, "
                    + "coalesce(sum(u.export_request_count), 0) as total_export_requests "
                    + "from api_usage_daily u "
                    + "join api_key k on k.key_id = u.key_id "
                    + "where k.owner = ? and u.usage_date = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedOwner);
                ps.setDate(2, Date.valueOf(usageDate));
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return new PortalUsageSummary(normalizedOwner, usageDate.toString(), 0L, 0L, 0L);
                    }
                    return new PortalUsageSummary(
                            normalizedOwner,
                            usageDate.toString(),
                            rs.getLong("total_requests"),
                            rs.getLong("total_bytes_out"),
                            rs.getLong("total_export_requests")
                    );
                }
            }
        } catch (Exception ignored) {
            return new PortalUsageSummary(normalizedOwner, usageDate.toString(), 0L, 0L, 0L);
        }
    }

    public List<BillingPlanSummary> listPlans() {
        if (!enabled) {
            return List.of();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select plan_id, display_name, monthly_price_cents, requests_per_day, searches_per_day, "
                    + "exports_per_day, max_results_per_request, bytes_out_per_day, concurrent_requests, "
                    + "requests_per_minute, burst_capacity, export_allowed, stripe_price_id, enabled, updated_at "
                    + "from billing_plan order by monthly_price_cents asc, plan_id asc";
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                List<BillingPlanSummary> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new BillingPlanSummary(
                            rs.getString("plan_id"),
                            rs.getString("display_name"),
                            rs.getInt("monthly_price_cents"),
                            rs.getInt("requests_per_day"),
                            rs.getInt("searches_per_day"),
                            rs.getInt("exports_per_day"),
                            rs.getInt("max_results_per_request"),
                            rs.getLong("bytes_out_per_day"),
                            rs.getInt("concurrent_requests"),
                            rs.getInt("requests_per_minute"),
                            rs.getInt("burst_capacity"),
                            rs.getBoolean("export_allowed"),
                            rs.getString("stripe_price_id"),
                            rs.getBoolean("enabled"),
                            toIso(rs.getTimestamp("updated_at"))
                    ));
                }
                return out;
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public Optional<BillingCustomerSummary> customerById(String customerId) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID uuid = parseUuid(customerId);
        if (uuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select customer_id, owner, plan_id, stripe_customer_id, subscription_status, "
                    + "current_period_start, current_period_end, grace_until, cancel_at_period_end, "
                    + "created_at, updated_at from billing_customer where customer_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapCustomer(rs));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<BillingCustomerSummary> customerByOwner(String owner) {
        if (!enabled || owner == null || owner.isBlank()) {
            return Optional.empty();
        }
        String normalizedOwner = normalizeOwner(owner);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select customer_id, owner, plan_id, stripe_customer_id, subscription_status, "
                    + "current_period_start, current_period_end, grace_until, cancel_at_period_end, "
                    + "created_at, updated_at from billing_customer where owner = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedOwner);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapCustomer(rs));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<BillingCustomerSummary> customerByStripeCustomerId(String stripeCustomerId) {
        if (!enabled || stripeCustomerId == null || stripeCustomerId.isBlank()) {
            return Optional.empty();
        }
        String normalized = stripeCustomerId.trim();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select customer_id, owner, plan_id, stripe_customer_id, subscription_status, "
                    + "current_period_start, current_period_end, grace_until, cancel_at_period_end, "
                    + "created_at, updated_at from billing_customer where stripe_customer_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalized);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapCustomer(rs));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public PortalRbacContext ensurePortalRbac(String owner, boolean globalAdminSeed) {
        if (!enabled || owner == null || owner.isBlank()) {
            return PortalRbacContext.anonymous();
        }
        String normalizedOwner = normalizeOwner(owner);
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            PortalRbacContext existing = loadPortalRbac(conn, normalizedOwner).orElse(null);
            String tenantId = tenantIdForOwner(conn, normalizedOwner).orElse(null);
            PortalRole role = globalAdminSeed
                    ? PortalRole.GLOBAL_ADMIN
                    : (tenantId == null ? PortalRole.TENANT_USER : PortalRole.TENANT_ADMIN);
            if (existing != null) {
                PortalRole existingRole = PortalRole.fromWire(existing.role());
                boolean promoteToGlobal = role == PortalRole.GLOBAL_ADMIN && existingRole != PortalRole.GLOBAL_ADMIN;
                boolean promoteToTenantAdmin = role == PortalRole.TENANT_ADMIN && existingRole == PortalRole.TENANT_USER;
                boolean tenantChanged = tenantId != null && (existing.tenantId() == null || !tenantId.equals(existing.tenantId()));
                if (!promoteToGlobal && !promoteToTenantAdmin && !tenantChanged) {
                    conn.commit();
                    return existing;
                }
            }

            String sql = "insert into portal_user_role (owner, role, tenant_id, created_at, updated_at) "
                    + "values (?, ?, ?, ?, ?) "
                    + "on conflict (owner) do update set role = excluded.role, "
                    + "tenant_id = coalesce(excluded.tenant_id, portal_user_role.tenant_id), updated_at = excluded.updated_at";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizedOwner);
                ps.setString(2, role.wire());
                if (tenantId == null) {
                    ps.setNull(3, java.sql.Types.OTHER);
                } else {
                    ps.setObject(3, UUID.fromString(tenantId));
                }
                ps.setTimestamp(4, Timestamp.from(now));
                ps.setTimestamp(5, Timestamp.from(now));
                ps.executeUpdate();
            }
            conn.commit();
            return new PortalRbacContext(normalizedOwner, role.wire(), tenantId, role == PortalRole.GLOBAL_ADMIN);
        } catch (Exception e) {
            return fallbackPortalRbac(normalizedOwner, globalAdminSeed);
        }
    }

    public PortalRbacContext portalRbacForOwner(String owner) {
        if (!enabled || owner == null || owner.isBlank()) {
            return PortalRbacContext.anonymous();
        }
        String normalizedOwner = normalizeOwner(owner);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            return loadPortalRbac(conn, normalizedOwner)
                    .orElseGet(() -> fallbackPortalRbac(normalizedOwner, false));
        } catch (Exception ignored) {
            return fallbackPortalRbac(normalizedOwner, false);
        }
    }

    public Optional<String> tenantIdForOwner(String owner) {
        if (!enabled || owner == null || owner.isBlank()) {
            return Optional.empty();
        }
        String normalizedOwner = normalizeOwner(owner);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            return tenantIdForOwner(conn, normalizedOwner);
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<String> tenantIdForCustomer(String customerId) {
        if (!enabled || customerId == null || customerId.isBlank()) {
            return Optional.empty();
        }
        UUID customerUuid = parseUuid(customerId);
        if (customerUuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement(
                    "select tenant_id from billing_customer where customer_id = ?")) {
                ps.setObject(1, customerUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.ofNullable(toNullableString(rs.getObject("tenant_id")));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Set<String> ownersForTenant(String tenantId, int limit) {
        if (!enabled) {
            return Set.of();
        }
        UUID tenantUuid = parseUuid(tenantId);
        if (tenantUuid == null) {
            return Set.of();
        }
        int safeLimit = Math.max(1, Math.min(5000, limit));
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select owner from tenant_owner where tenant_id = ? order by owner asc limit ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, tenantUuid);
                ps.setInt(2, safeLimit);
                try (ResultSet rs = ps.executeQuery()) {
                    Set<String> out = new HashSet<>();
                    while (rs.next()) {
                        String owner = normalizeOptional(rs.getString("owner"));
                        if (owner != null) {
                            out.add(owner.toLowerCase(Locale.ROOT));
                        }
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return Set.of();
        }
    }

    public Optional<ApiKeySummary> firstActiveKeyForCustomer(String customerId) {
        if (!enabled || customerId == null || customerId.isBlank()) {
            return Optional.empty();
        }
        UUID customerUuid = parseUuid(customerId);
        if (customerUuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select key_id, key_prefix, name, owner, customer_id, coalesce(plan_id, plan) as plan_id, enabled, "
                    + "daily_request_quota, daily_search_quota, daily_export_quota, requests_per_minute, burst_capacity, "
                    + "max_results_per_request, bytes_out_per_day, concurrent_requests, export_allowed, "
                    + "created_at, rotated_at, revoked_at, last_used_at "
                    + "from api_key where customer_id = ? and enabled = true and revoked_at is null "
                    + "order by created_at asc limit 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, customerUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapSummary(rs));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<ApiKeyIssueResult> createProvisioningKey(
            String customerId,
            String preferredPlan,
            String keyName
    ) {
        if (!enabled || customerId == null || customerId.isBlank()) {
            return Optional.empty();
        }
        BillingCustomerSummary customer = customerById(customerId).orElse(null);
        if (customer == null) {
            return Optional.empty();
        }
        ApiKeyCreateRequest create = new ApiKeyCreateRequest();
        create.setOwner(customer.owner());
        create.setCustomerId(customer.customerId());
        create.setPlan(preferredPlan == null || preferredPlan.isBlank() ? customer.planId() : preferredPlan);
        create.setName(normalizeOptional(keyName) == null ? "default" : normalizeOptional(keyName));
        try {
            return Optional.of(createKey(create));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public boolean isBillingFulfillmentCompleted(String eventId) {
        if (!enabled || eventId == null || eventId.isBlank()) {
            return false;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement(
                    "select 1 from billing_fulfillment where event_id = ? and status = ? limit 1")) {
                ps.setString(1, eventId.trim());
                ps.setString(2, "SUCCESS");
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    public void recordBillingFulfillment(
            String eventId,
            String customerId,
            String owner,
            String tenantId,
            String planId,
            String apiKeyId,
            String status,
            String message
    ) {
        if (!enabled || eventId == null || eventId.isBlank()) {
            return;
        }
        UUID customerUuid = parseUuid(customerId);
        UUID tenantUuid = parseUuid(tenantId);
        UUID keyUuid = parseUuid(apiKeyId);
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "insert into billing_fulfillment ("
                    + "event_id, customer_id, owner, tenant_id, plan_id, api_key_id, status, message, created_at, updated_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (event_id) do update set "
                    + "customer_id = coalesce(excluded.customer_id, billing_fulfillment.customer_id), "
                    + "owner = coalesce(excluded.owner, billing_fulfillment.owner), "
                    + "tenant_id = coalesce(excluded.tenant_id, billing_fulfillment.tenant_id), "
                    + "plan_id = coalesce(excluded.plan_id, billing_fulfillment.plan_id), "
                    + "api_key_id = coalesce(excluded.api_key_id, billing_fulfillment.api_key_id), "
                    + "status = excluded.status, "
                    + "message = excluded.message, "
                    + "updated_at = excluded.updated_at";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, eventId.trim());
                if (customerUuid == null) {
                    ps.setNull(2, java.sql.Types.OTHER);
                } else {
                    ps.setObject(2, customerUuid);
                }
                ps.setString(3, normalizeOptional(owner));
                if (tenantUuid == null) {
                    ps.setNull(4, java.sql.Types.OTHER);
                } else {
                    ps.setObject(4, tenantUuid);
                }
                ps.setString(5, normalizeOptional(planId));
                if (keyUuid == null) {
                    ps.setNull(6, java.sql.Types.OTHER);
                } else {
                    ps.setObject(6, keyUuid);
                }
                ps.setString(7, normalizeOptional(status) == null ? "RECEIVED" : normalizeOptional(status).toUpperCase(Locale.ROOT));
                ps.setString(8, normalizeOptional(message));
                ps.setTimestamp(9, Timestamp.from(now));
                ps.setTimestamp(10, Timestamp.from(now));
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
    }

    public Optional<BillingFulfillmentStatus> billingFulfillmentByEvent(String eventId) {
        if (!enabled || eventId == null || eventId.isBlank()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select event_id, status, message, customer_id, owner, tenant_id, plan_id, api_key_id, updated_at "
                    + "from billing_fulfillment where event_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, eventId.trim());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new BillingFulfillmentStatus(
                            rs.getString("event_id"),
                            rs.getString("status"),
                            rs.getString("message"),
                            toNullableString(rs.getObject("customer_id")),
                            rs.getString("owner"),
                            toNullableString(rs.getObject("tenant_id")),
                            rs.getString("plan_id"),
                            toNullableString(rs.getObject("api_key_id")),
                            toIso(rs.getTimestamp("updated_at"))
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public Optional<BillingPlanSummary> planById(String planId) {
        if (!enabled || planId == null || planId.isBlank()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select plan_id, display_name, monthly_price_cents, requests_per_day, searches_per_day, "
                    + "exports_per_day, max_results_per_request, bytes_out_per_day, concurrent_requests, "
                    + "requests_per_minute, burst_capacity, export_allowed, stripe_price_id, enabled, updated_at "
                    + "from billing_plan where plan_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, planId.trim().toLowerCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new BillingPlanSummary(
                            rs.getString("plan_id"),
                            rs.getString("display_name"),
                            rs.getInt("monthly_price_cents"),
                            rs.getInt("requests_per_day"),
                            rs.getInt("searches_per_day"),
                            rs.getInt("exports_per_day"),
                            rs.getInt("max_results_per_request"),
                            rs.getLong("bytes_out_per_day"),
                            rs.getInt("concurrent_requests"),
                            rs.getInt("requests_per_minute"),
                            rs.getInt("burst_capacity"),
                            rs.getBoolean("export_allowed"),
                            rs.getString("stripe_price_id"),
                            rs.getBoolean("enabled"),
                            toIso(rs.getTimestamp("updated_at"))
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public boolean attachStripeCustomer(String customerId, String stripeCustomerId) {
        if (!enabled || stripeCustomerId == null || stripeCustomerId.isBlank()) {
            return false;
        }
        UUID customerUuid = parseUuid(customerId);
        if (customerUuid == null) {
            return false;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update billing_customer set stripe_customer_id = ?, updated_at = ? where customer_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, stripeCustomerId.trim());
                ps.setTimestamp(2, Timestamp.from(Instant.now()));
                ps.setObject(3, customerUuid);
                return ps.executeUpdate() > 0;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    public Optional<String> planIdByStripePriceId(String stripePriceId) {
        if (!enabled || stripePriceId == null || stripePriceId.isBlank()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement(
                    "select plan_id from billing_plan where stripe_price_id = ? and enabled = true limit 1")) {
                ps.setString(1, stripePriceId.trim());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(rs.getString("plan_id"));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public BillingCustomerSummary upsertCustomer(BillingCustomerUpsertRequest request) {
        requireEnabled();
        if (request == null || request.getOwner() == null || request.getOwner().isBlank()) {
            throw new IllegalArgumentException("owner is required.");
        }
        ApiPlan plan = ApiPlan.fromString(request.getPlanId());
        String owner = normalizeOwner(request.getOwner());
        String stripeCustomerId = normalizeOptional(request.getStripeCustomerId());
        int graceDays = request.getGracePeriodDays() == null ? defaultGracePeriodDays : Math.max(0, request.getGracePeriodDays());
        Instant now = Instant.now();
        Instant currentPeriodStart = now;
        Instant currentPeriodEnd = now.plusSeconds(30L * 24L * 60L * 60L);
        Instant graceUntil = currentPeriodEnd.plusSeconds((long) graceDays * 24L * 60L * 60L);

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);
            UUID requestedTenant = null;
            if (request.getTenantId() != null && !request.getTenantId().isBlank()) {
                requestedTenant = parseUuid(request.getTenantId());
                if (requestedTenant == null) {
                    throw new IllegalArgumentException("Invalid tenantId.");
                }
            }
            UUID tenantForOwner = resolveOrCreateTenantForOwner(conn, owner, requestedTenant, now);

            String existingSql = "select customer_id from billing_customer where owner = ?";
            UUID customerId;
            try (PreparedStatement ps = conn.prepareStatement(existingSql)) {
                ps.setString(1, owner);
                try (ResultSet rs = ps.executeQuery()) {
                    customerId = rs.next() ? (UUID) rs.getObject("customer_id") : UUID.randomUUID();
                }
            }

            String upsertSql = "insert into billing_customer ("
                    + "customer_id, owner, tenant_id, plan_id, stripe_customer_id, subscription_status, "
                    + "current_period_start, current_period_end, grace_until, cancel_at_period_end, created_at, updated_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (owner) do update set "
                    + "tenant_id = coalesce(excluded.tenant_id, billing_customer.tenant_id), "
                    + "plan_id = excluded.plan_id, "
                    + "stripe_customer_id = coalesce(excluded.stripe_customer_id, billing_customer.stripe_customer_id), "
                    + "subscription_status = excluded.subscription_status, "
                    + "current_period_start = excluded.current_period_start, "
                    + "current_period_end = excluded.current_period_end, "
                    + "grace_until = excluded.grace_until, "
                    + "cancel_at_period_end = excluded.cancel_at_period_end, "
                    + "updated_at = excluded.updated_at";
            try (PreparedStatement ps = conn.prepareStatement(upsertSql)) {
                ps.setObject(1, customerId);
                ps.setString(2, owner);
                if (tenantForOwner == null) {
                    ps.setNull(3, java.sql.Types.OTHER);
                } else {
                    ps.setObject(3, tenantForOwner);
                }
                ps.setString(4, plan.wire);
                ps.setString(5, stripeCustomerId);
                ps.setString(6, "active");
                ps.setTimestamp(7, Timestamp.from(currentPeriodStart));
                ps.setTimestamp(8, Timestamp.from(currentPeriodEnd));
                ps.setTimestamp(9, Timestamp.from(graceUntil));
                ps.setBoolean(10, false);
                ps.setTimestamp(11, Timestamp.from(now));
                ps.setTimestamp(12, Timestamp.from(now));
                ps.executeUpdate();
            }

            applyPlanToApiKeys(conn, customerId, plan, now);
            conn.commit();
            return customerById(customerId.toString()).orElseThrow();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to upsert customer: " + e.getMessage(), e);
        }
    }

    public Optional<BillingPlanChangeResult> changeCustomerPlan(
            String customerId,
            String newPlanId,
            boolean applyNow,
            String reason
    ) {
        if (!enabled) {
            return Optional.empty();
        }
        UUID uuid = parseUuid(customerId);
        if (uuid == null) {
            return Optional.empty();
        }
        ApiPlan plan;
        try {
            plan = ApiPlan.fromString(newPlanId);
        } catch (Exception e) {
            return Optional.empty();
        }

        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            String oldPlanId;
            String subscriptionStatus;
            try (PreparedStatement ps = conn.prepareStatement(
                    "select plan_id, subscription_status from billing_customer where customer_id = ?")) {
                ps.setObject(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return Optional.empty();
                    }
                    oldPlanId = rs.getString("plan_id");
                    subscriptionStatus = rs.getString("subscription_status");
                }
            }

            String applyMode = applyNow ? "IMMEDIATE" : "NEXT_CYCLE";
            Instant effectiveAt = applyNow ? now : null;
            if (applyNow) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "update billing_customer set plan_id = ?, updated_at = ? where customer_id = ?")) {
                    ps.setString(1, plan.wire);
                    ps.setTimestamp(2, Timestamp.from(now));
                    ps.setObject(3, uuid);
                    ps.executeUpdate();
                }
                applyPlanToApiKeys(conn, uuid, plan, now);
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "insert into billing_subscription_change ("
                            + "customer_id, old_plan_id, new_plan_id, apply_mode, reason, effective_at, created_at"
                            + ") values (?, ?, ?, ?, ?, ?, ?)")) {
                ps.setObject(1, uuid);
                ps.setString(2, oldPlanId);
                ps.setString(3, plan.wire);
                ps.setString(4, applyMode);
                ps.setString(5, normalizeOptional(reason));
                ps.setTimestamp(6, Timestamp.from(applyNow ? effectiveAt : now));
                ps.setTimestamp(7, Timestamp.from(now));
                ps.executeUpdate();
            }

            conn.commit();
            return Optional.of(new BillingPlanChangeResult(
                    uuid.toString(),
                    oldPlanId,
                    plan.wire,
                    applyMode,
                    (applyNow ? effectiveAt : now).toString(),
                    subscriptionStatus
            ));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public boolean updateSubscriptionStatus(
            String customerId,
            String subscriptionStatus,
            Instant currentPeriodEnd,
            Instant graceUntil,
            boolean cancelAtPeriodEnd
    ) {
        if (!enabled) {
            return false;
        }
        UUID uuid = parseUuid(customerId);
        if (uuid == null) {
            return false;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "update billing_customer set subscription_status = ?, current_period_end = ?, grace_until = ?, "
                    + "cancel_at_period_end = ?, updated_at = ? where customer_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, normalizeOptional(subscriptionStatus) == null ? "active" : subscriptionStatus);
                ps.setTimestamp(2, Timestamp.from(currentPeriodEnd == null ? Instant.now() : currentPeriodEnd));
                if (graceUntil == null) {
                    ps.setNull(3, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
                } else {
                    ps.setTimestamp(3, Timestamp.from(graceUntil));
                }
                ps.setBoolean(4, cancelAtPeriodEnd);
                ps.setTimestamp(5, Timestamp.from(Instant.now()));
                ps.setObject(6, uuid);
                return ps.executeUpdate() > 0;
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    private static BillingCustomerSummary mapCustomer(ResultSet rs) throws Exception {
        return new BillingCustomerSummary(
                toStringSafe(rs.getObject("customer_id")),
                rs.getString("owner"),
                rs.getString("plan_id"),
                rs.getString("stripe_customer_id"),
                rs.getString("subscription_status"),
                toIso(rs.getTimestamp("current_period_start")),
                toIso(rs.getTimestamp("current_period_end")),
                toIso(rs.getTimestamp("grace_until")),
                rs.getBoolean("cancel_at_period_end"),
                toIso(rs.getTimestamp("created_at")),
                toIso(rs.getTimestamp("updated_at"))
        );
    }

    private void applyPlanToApiKeys(Connection conn, UUID customerId, ApiPlan plan, Instant now) throws Exception {
        String sql = "update api_key set "
                + "plan = ?, plan_id = ?, "
                + "tenant_id = coalesce(tenant_id, (select tenant_id from billing_customer where customer_id = ?)), "
                + "daily_request_quota = ?, daily_search_quota = ?, daily_export_quota = ?, "
                + "bytes_out_per_day = ?, concurrent_requests = ?, "
                + "requests_per_minute = ?, burst_capacity = ?, max_results_per_request = ?, export_allowed = ? "
                + "where customer_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, plan.wire);
            ps.setString(2, plan.wire);
            ps.setObject(3, customerId);
            ps.setInt(4, plan.dailyRequestQuota);
            ps.setInt(5, plan.dailySearchQuota);
            ps.setInt(6, plan.dailyExportQuota);
            ps.setLong(7, plan.bytesOutPerDay);
            ps.setInt(8, plan.concurrentRequests);
            ps.setInt(9, plan.requestsPerMinute);
            ps.setInt(10, plan.burstCapacity);
            ps.setInt(11, plan.maxResultsPerRequest);
            ps.setBoolean(12, plan.exportAllowed);
            ps.setObject(13, customerId);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "update billing_customer set updated_at = ? where customer_id = ?")) {
            ps.setTimestamp(1, Timestamp.from(now));
            ps.setObject(2, customerId);
            ps.executeUpdate();
        }
    }

    public void recordBillingEvent(
            String eventId,
            String provider,
            String eventType,
            String payloadJson,
            String status,
            String errorMessage
    ) {
        if (!enabled || eventId == null || eventId.isBlank()) {
            return;
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "insert into billing_event ("
                    + "event_id, provider, event_type, payload_json, status, error_message, received_at, processed_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (event_id) do update set "
                    + "status = excluded.status, "
                    + "error_message = excluded.error_message, "
                    + "processed_at = excluded.processed_at";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, eventId);
                ps.setString(2, normalizeOptional(provider) == null ? "stripe" : provider);
                ps.setString(3, normalizeOptional(eventType) == null ? "unknown" : eventType);
                ps.setString(4, payloadJson == null ? "{}" : payloadJson);
                ps.setString(5, normalizeOptional(status) == null ? "RECEIVED" : status);
                ps.setString(6, normalizeOptional(errorMessage));
                ps.setTimestamp(7, Timestamp.from(Instant.now()));
                ps.setTimestamp(8, Timestamp.from(Instant.now()));
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
    }

    private UsageTotals loadUsageTotals(UUID keyId, LocalDate usageDate) {
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select "
                    + "coalesce(sum(request_count), 0) as total_requests, "
                    + "coalesce(sum(case when endpoint_group = 'search' then request_count else 0 end), 0) as search_requests, "
                    + "coalesce(sum(case when endpoint_group = 'export' then request_count else 0 end), 0) as export_requests, "
                    + "coalesce(sum(bytes_out), 0) as total_bytes_out "
                    + "from api_usage_daily where key_id = ? and usage_date = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, keyId);
                ps.setDate(2, Date.valueOf(usageDate));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return new UsageTotals(
                                rs.getLong("total_requests"),
                                rs.getLong("search_requests"),
                                rs.getLong("export_requests"),
                                rs.getLong("total_bytes_out")
                        );
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return new UsageTotals(0L, 0L, 0L, 0L);
    }

    private static ApiKeySummary mapSummary(ResultSet rs) throws Exception {
        return new ApiKeySummary(
                toStringSafe(rs.getObject("key_id")),
                rs.getString("key_prefix"),
                rs.getString("name"),
                rs.getString("owner"),
                toStringSafe(rs.getObject("customer_id")),
                rs.getString("plan_id"),
                rs.getBoolean("enabled"),
                rs.getInt("daily_request_quota"),
                rs.getInt("daily_search_quota"),
                rs.getInt("daily_export_quota"),
                rs.getLong("bytes_out_per_day"),
                rs.getInt("concurrent_requests"),
                rs.getInt("requests_per_minute"),
                rs.getInt("burst_capacity"),
                rs.getInt("max_results_per_request"),
                rs.getBoolean("export_allowed"),
                toIso(rs.getTimestamp("created_at")),
                toIso(rs.getTimestamp("rotated_at")),
                toIso(rs.getTimestamp("revoked_at")),
                toIso(rs.getTimestamp("last_used_at"))
        );
    }

    private CustomerEntitlement resolveOrCreateCustomerEntitlement(
            Connection conn,
            ApiKeyCreateRequest request,
            String owner,
            ApiPlan requestedPlan,
            Instant now
    ) throws Exception {
        UUID requestedTenant = null;
        if (request != null && request.getTenantId() != null && !request.getTenantId().isBlank()) {
            requestedTenant = parseUuid(request.getTenantId());
            if (requestedTenant == null) {
                throw new IllegalArgumentException("Invalid tenantId.");
            }
        }
        UUID tenantForOwner = resolveOrCreateTenantForOwner(conn, owner, requestedTenant, now);

        if (request != null && request.getCustomerId() != null && !request.getCustomerId().isBlank()) {
            UUID requestedCustomer = parseUuid(request.getCustomerId());
            if (requestedCustomer == null) {
                throw new IllegalArgumentException("Invalid customerId.");
            }
            String sql = "select customer_id, owner, plan_id, tenant_id from billing_customer where customer_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, requestedCustomer);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("Customer not found: " + request.getCustomerId());
                    }
                    String customerOwner = normalizeOwner(rs.getString("owner"));
                    if (!owner.equals(customerOwner)) {
                        throw new IllegalArgumentException("Customer owner mismatch.");
                    }
                    UUID customerTenant = (UUID) rs.getObject("tenant_id");
                    UUID effectiveTenant = customerTenant == null ? tenantForOwner : customerTenant;
                    if (tenantForOwner != null && effectiveTenant != null && !tenantForOwner.equals(effectiveTenant)) {
                        throw new IllegalArgumentException("Customer tenant mismatch.");
                    }
                    if (customerTenant == null && effectiveTenant != null) {
                        try (PreparedStatement update = conn.prepareStatement(
                                "update billing_customer set tenant_id = ?, updated_at = ? where customer_id = ?")) {
                            update.setObject(1, effectiveTenant);
                            update.setTimestamp(2, Timestamp.from(now));
                            update.setObject(3, requestedCustomer);
                            update.executeUpdate();
                        }
                    }
                    return new CustomerEntitlement(requestedCustomer, rs.getString("plan_id"), effectiveTenant);
                }
            }
        }

        String lookupSql = "select customer_id, plan_id, tenant_id from billing_customer where owner = ?";
        try (PreparedStatement ps = conn.prepareStatement(lookupSql)) {
            ps.setString(1, owner);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    UUID existingCustomer = (UUID) rs.getObject("customer_id");
                    UUID existingTenant = (UUID) rs.getObject("tenant_id");
                    UUID effectiveTenant = existingTenant == null ? tenantForOwner : existingTenant;
                    if (tenantForOwner != null && effectiveTenant != null && !tenantForOwner.equals(effectiveTenant)) {
                        throw new IllegalArgumentException("Owner tenant mismatch.");
                    }
                    if (existingTenant == null && effectiveTenant != null) {
                        try (PreparedStatement update = conn.prepareStatement(
                                "update billing_customer set tenant_id = ?, updated_at = ? where customer_id = ?")) {
                            update.setObject(1, effectiveTenant);
                            update.setTimestamp(2, Timestamp.from(now));
                            update.setObject(3, existingCustomer);
                            update.executeUpdate();
                        }
                    }
                    return new CustomerEntitlement(existingCustomer, rs.getString("plan_id"), effectiveTenant);
                }
            }
        }

        UUID customerId = UUID.randomUUID();
        Instant periodStart = now;
        Instant periodEnd = now.plusSeconds(30L * 24L * 60L * 60L);
        Instant graceUntil = periodEnd.plusSeconds((long) defaultGracePeriodDays * 24L * 60L * 60L);
        String insertSql = "insert into billing_customer ("
                + "customer_id, owner, tenant_id, plan_id, stripe_customer_id, subscription_status, "
                + "current_period_start, current_period_end, grace_until, cancel_at_period_end, created_at, updated_at"
                + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            ps.setObject(1, customerId);
            ps.setString(2, owner);
            if (tenantForOwner == null) {
                ps.setNull(3, java.sql.Types.OTHER);
            } else {
                ps.setObject(3, tenantForOwner);
            }
            ps.setString(4, requestedPlan.wire);
            ps.setString(5, null);
            ps.setString(6, "active");
            ps.setTimestamp(7, Timestamp.from(periodStart));
            ps.setTimestamp(8, Timestamp.from(periodEnd));
            ps.setTimestamp(9, Timestamp.from(graceUntil));
            ps.setBoolean(10, false);
            ps.setTimestamp(11, Timestamp.from(now));
            ps.setTimestamp(12, Timestamp.from(now));
            ps.executeUpdate();
        }
        return new CustomerEntitlement(customerId, requestedPlan.wire, tenantForOwner);
    }

    private UUID resolveOrCreateTenantForOwner(Connection conn, String owner, UUID requestedTenant, Instant now) throws Exception {
        UUID existingTenant = null;
        try (PreparedStatement ps = conn.prepareStatement("select tenant_id from tenant_owner where owner = ?")) {
            ps.setString(1, owner);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    existingTenant = (UUID) rs.getObject("tenant_id");
                }
            }
        }
        if (existingTenant != null) {
            if (requestedTenant != null && !requestedTenant.equals(existingTenant)) {
                throw new IllegalArgumentException("Owner is already mapped to another tenant.");
            }
            return existingTenant;
        }

        UUID targetTenant = requestedTenant == null ? UUID.randomUUID() : requestedTenant;
        ensureTenantExists(conn, targetTenant, owner, now);
        try (PreparedStatement ps = conn.prepareStatement(
                "insert into tenant_owner (owner, tenant_id, created_at) values (?, ?, ?) "
                        + "on conflict (owner) do update set tenant_id = excluded.tenant_id")) {
            ps.setString(1, owner);
            ps.setObject(2, targetTenant);
            ps.setTimestamp(3, Timestamp.from(now));
            ps.executeUpdate();
        }
        return targetTenant;
    }

    private Optional<PortalRbacContext> loadPortalRbac(Connection conn, String owner) throws Exception {
        String sql = "select owner, role, tenant_id from portal_user_role where owner = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, owner);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                String role = PortalRole.fromWire(rs.getString("role")).wire();
                String tenantId = toNullableString(rs.getObject("tenant_id"));
                boolean global = PortalRole.GLOBAL_ADMIN.wire().equals(role);
                return Optional.of(new PortalRbacContext(owner, role, tenantId, global));
            }
        }
    }

    private Optional<String> tenantIdForOwner(Connection conn, String owner) throws Exception {
        String sql = "select tenant_id from tenant_owner where owner = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, owner);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.ofNullable(toNullableString(rs.getObject("tenant_id")));
            }
        }
    }

    private PortalRbacContext fallbackPortalRbac(String owner, boolean globalAdminSeed) {
        String tenantId = tenantIdForOwner(owner).orElse(null);
        if (globalAdminSeed) {
            return new PortalRbacContext(owner, PortalRole.GLOBAL_ADMIN.wire(), null, true);
        }
        if (tenantId != null) {
            return new PortalRbacContext(owner, PortalRole.TENANT_ADMIN.wire(), tenantId, false);
        }
        return new PortalRbacContext(owner, PortalRole.TENANT_USER.wire(), null, false);
    }

    private static void ensureTenantExists(Connection conn, UUID tenantId, String owner, Instant now) throws Exception {
        String slug = "t-" + tenantId.toString().replace("-", "").substring(0, 12);
        String displayName = owner == null || owner.isBlank() ? slug : owner;
        try (PreparedStatement ps = conn.prepareStatement(
                "insert into tenant (tenant_id, slug, name, created_at, updated_at) values (?, ?, ?, ?, ?) "
                        + "on conflict (tenant_id) do nothing")) {
            ps.setObject(1, tenantId);
            ps.setString(2, slug);
            ps.setString(3, displayName);
            ps.setTimestamp(4, Timestamp.from(now));
            ps.setTimestamp(5, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    private QuotaPolicy resolvePolicy(ApiPlan plan, ApiKeyCreateRequest request) {
        int dailyRequestQuota = resolvePositive(request.getDailyRequestQuota(), plan.dailyRequestQuota);
        int dailySearchQuota = resolvePositive(request.getDailySearchQuota(), plan.dailySearchQuota);
        int dailyExportQuota = Math.max(0, resolvePositive(request.getDailyExportQuota(), plan.dailyExportQuota));
        long bytesOutPerDay = resolvePositiveLong(request.getBytesOutPerDay(), plan.bytesOutPerDay);
        int concurrentRequests = resolvePositive(request.getConcurrentRequests(), plan.concurrentRequests);
        int requestsPerMinute = resolvePositive(request.getRequestsPerMinute(), plan.requestsPerMinute);
        int burstCapacity = resolvePositive(request.getBurstCapacity(), plan.burstCapacity);
        int maxResults = resolvePositive(request.getMaxResultsPerRequest(), plan.maxResultsPerRequest);
        boolean exportAllowed = request.getExportAllowed() == null ? plan.exportAllowed : request.getExportAllowed();

        int normalizedBurst = Math.max(1, burstCapacity);
        int normalizedSearchQuota = Math.min(dailySearchQuota, dailyRequestQuota);
        int normalizedExportQuota = exportAllowed ? Math.min(dailyExportQuota, dailyRequestQuota) : 0;
        return new QuotaPolicy(
                dailyRequestQuota,
                normalizedSearchQuota,
                normalizedExportQuota,
                bytesOutPerDay,
                concurrentRequests,
                requestsPerMinute,
                normalizedBurst,
                maxResults,
                exportAllowed
        );
    }

    private static int resolvePositive(Integer requested, int fallback) {
        if (requested == null || requested <= 0) {
            return Math.max(1, fallback);
        }
        return requested;
    }

    private static long resolvePositiveLong(Long requested, long fallback) {
        if (requested == null || requested <= 0L) {
            return Math.max(1L, fallback);
        }
        return requested;
    }

    private static String generateApiTokenBody(SecureRandom random) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String generateRawKey() {
        return "ak_" + generateApiTokenBody(secureRandom);
    }

    private static String prefixOf(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return "ak_unknown";
        }
        return rawKey.length() <= 12 ? rawKey : rawKey.substring(0, 12);
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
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

    private void runAutoCreateFallback(Connection conn) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists billing_plan ("
                        + "plan_id varchar(32) primary key, "
                        + "display_name varchar(64) not null, "
                        + "monthly_price_cents integer not null, "
                        + "requests_per_day integer not null, "
                        + "searches_per_day integer not null, "
                        + "exports_per_day integer not null, "
                        + "max_results_per_request integer not null, "
                        + "bytes_out_per_day bigint not null, "
                        + "concurrent_requests integer not null, "
                        + "requests_per_minute integer not null, "
                        + "burst_capacity integer not null, "
                        + "export_allowed boolean not null, "
                        + "stripe_price_id varchar(128) null, "
                        + "enabled boolean not null default true, "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }

        for (ApiPlan plan : ApiPlan.values()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "insert into billing_plan ("
                            + "plan_id, display_name, monthly_price_cents, requests_per_day, searches_per_day, exports_per_day, "
                            + "max_results_per_request, bytes_out_per_day, concurrent_requests, requests_per_minute, burst_capacity, export_allowed"
                            + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                            + "on conflict (plan_id) do update set "
                            + "display_name = excluded.display_name, "
                            + "monthly_price_cents = excluded.monthly_price_cents, "
                            + "requests_per_day = excluded.requests_per_day, "
                            + "searches_per_day = excluded.searches_per_day, "
                            + "exports_per_day = excluded.exports_per_day, "
                            + "max_results_per_request = excluded.max_results_per_request, "
                            + "bytes_out_per_day = excluded.bytes_out_per_day, "
                            + "concurrent_requests = excluded.concurrent_requests, "
                            + "requests_per_minute = excluded.requests_per_minute, "
                            + "burst_capacity = excluded.burst_capacity, "
                            + "export_allowed = excluded.export_allowed, "
                            + "updated_at = now()"
            )) {
                ps.setString(1, plan.wire);
                ps.setString(2, plan.displayName);
                ps.setInt(3, plan.monthlyPriceCents);
                ps.setInt(4, plan.dailyRequestQuota);
                ps.setInt(5, plan.dailySearchQuota);
                ps.setInt(6, plan.dailyExportQuota);
                ps.setInt(7, plan.maxResultsPerRequest);
                ps.setLong(8, plan.bytesOutPerDay);
                ps.setInt(9, plan.concurrentRequests);
                ps.setInt(10, plan.requestsPerMinute);
                ps.setInt(11, plan.burstCapacity);
                ps.setBoolean(12, plan.exportAllowed);
                ps.execute();
            }
        }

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
                "create table if not exists tenant_owner ("
                        + "owner varchar(255) primary key, "
                        + "tenant_id uuid not null references tenant(tenant_id) on delete cascade, "
                        + "created_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists billing_customer ("
                        + "customer_id uuid primary key, "
                        + "owner varchar(255) not null unique, "
                        + "tenant_id uuid null references tenant(tenant_id), "
                        + "plan_id varchar(32) not null references billing_plan(plan_id), "
                        + "stripe_customer_id varchar(128) null, "
                        + "subscription_status varchar(32) not null default 'active', "
                        + "current_period_start timestamptz not null, "
                        + "current_period_end timestamptz not null, "
                        + "grace_until timestamptz null, "
                        + "cancel_at_period_end boolean not null default false, "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists api_key ("
                        + "key_id uuid primary key, "
                        + "key_prefix varchar(32) not null, "
                        + "key_hash varchar(64) not null unique, "
                        + "name varchar(128) null, "
                        + "owner varchar(255) not null, "
                        + "customer_id uuid null references billing_customer(customer_id), "
                        + "tenant_id uuid null references tenant(tenant_id), "
                        + "plan varchar(32) not null, "
                        + "plan_id varchar(32) null references billing_plan(plan_id), "
                        + "enabled boolean not null default true, "
                        + "daily_request_quota integer not null, "
                        + "daily_search_quota integer not null, "
                        + "daily_export_quota integer not null, "
                        + "bytes_out_per_day bigint not null default 500000000, "
                        + "concurrent_requests integer not null default 2, "
                        + "requests_per_minute integer not null, "
                        + "burst_capacity integer not null, "
                        + "max_results_per_request integer not null, "
                        + "export_allowed boolean not null, "
                        + "created_at timestamptz not null default now(), "
                        + "rotated_at timestamptz null, "
                        + "revoked_at timestamptz null, "
                        + "last_used_at timestamptz null"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table api_key add column if not exists customer_id uuid null references billing_customer(customer_id)"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table billing_customer add column if not exists tenant_id uuid null references tenant(tenant_id)"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table api_key add column if not exists tenant_id uuid null references tenant(tenant_id)"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table api_key add column if not exists plan_id varchar(32) null references billing_plan(plan_id)"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table api_key add column if not exists bytes_out_per_day bigint not null default 500000000"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "alter table api_key add column if not exists concurrent_requests integer not null default 2"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "update api_key set plan_id = coalesce(plan_id, plan) where plan_id is null"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists api_usage_daily ("
                        + "id bigserial primary key, "
                        + "key_id uuid not null references api_key(key_id) on delete cascade, "
                        + "usage_date date not null, "
                        + "endpoint_group varchar(32) not null, "
                        + "request_count bigint not null default 0, "
                        + "bytes_out bigint not null default 0, "
                        + "export_request_count bigint not null default 0, "
                        + "last_request_at timestamptz not null default now(), "
                        + "unique(key_id, usage_date, endpoint_group)"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create index if not exists ix_api_usage_daily_key_date on api_usage_daily(key_id, usage_date)"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists billing_event ("
                        + "id bigserial primary key, "
                        + "event_id varchar(128) not null unique, "
                        + "provider varchar(32) not null, "
                        + "event_type varchar(128) not null, "
                        + "payload_json text not null, "
                        + "status varchar(32) not null, "
                        + "error_message text null, "
                        + "received_at timestamptz not null default now(), "
                        + "processed_at timestamptz null"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists billing_subscription_change ("
                        + "id bigserial primary key, "
                        + "customer_id uuid not null references billing_customer(customer_id) on delete cascade, "
                        + "old_plan_id varchar(32) null, "
                        + "new_plan_id varchar(32) not null, "
                        + "apply_mode varchar(32) not null, "
                        + "reason varchar(64) null, "
                        + "effective_at timestamptz not null, "
                        + "created_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists portal_user_role ("
                        + "owner varchar(255) primary key, "
                        + "role varchar(32) not null, "
                        + "tenant_id uuid null references tenant(tenant_id), "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists billing_fulfillment ("
                        + "id bigserial primary key, "
                        + "event_id varchar(128) not null unique, "
                        + "customer_id uuid null references billing_customer(customer_id), "
                        + "owner varchar(255) null, "
                        + "tenant_id uuid null references tenant(tenant_id), "
                        + "plan_id varchar(32) null references billing_plan(plan_id), "
                        + "api_key_id uuid null references api_key(key_id), "
                        + "status varchar(32) not null, "
                        + "message text null, "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }
    }

    private Connection openConnection() throws Exception {
        validateConfiguration();
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    private void validateConfiguration() {
        if (!enabled) {
            return;
        }
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new IllegalStateException("crawler.metadata.jdbc-url is required when access control is enabled.");
        }
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new IllegalStateException("Access control is disabled.");
        }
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

    private static String normalizeOwner(String owner) {
        String normalized = normalizeOptional(owner);
        if (normalized == null) {
            throw new IllegalArgumentException("owner is required.");
        }
        return normalized.toLowerCase(Locale.ROOT);
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isBlank() ? null : normalized;
    }

    private static String toIso(Timestamp ts) {
        return ts == null ? null : ts.toInstant().toString();
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String toStringSafe(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String toNullableString(Object value) {
        return value == null ? null : value.toString();
    }

    public enum PortalRole {
        GLOBAL_ADMIN("global_admin"),
        TENANT_ADMIN("tenant_admin"),
        TENANT_USER("tenant_user");

        private final String wire;

        PortalRole(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        public static PortalRole fromWire(String raw) {
            if (raw == null || raw.isBlank()) {
                return TENANT_USER;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (PortalRole role : values()) {
                if (role.wire.equals(normalized)) {
                    return role;
                }
            }
            return TENANT_USER;
        }
    }

    public record PortalRbacContext(
            String owner,
            String role,
            String tenantId,
            boolean globalAdmin
    ) {
        public static PortalRbacContext anonymous() {
            return new PortalRbacContext("", PortalRole.TENANT_USER.wire(), null, false);
        }
    }

    public enum EndpointGroup {
        DATASET("dataset"),
        SEARCH("search"),
        EXPORT("export");

        private final String wire;

        EndpointGroup(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    public record ApiKeyAuthContext(
            UUID keyId,
            String keyIdText,
            String owner,
            String customerId,
            String tenantId,
            String plan,
            int dailyRequestQuota,
            int dailySearchQuota,
            int dailyExportQuota,
            long bytesOutPerDay,
            int concurrentRequests,
            int requestsPerMinute,
            int burstCapacity,
            int maxResultsPerRequest,
            boolean exportAllowed
    ) {
    }

    public record QuotaDecision(
            boolean allowed,
            int statusCode,
            String reasonCode,
            String message
    ) {
        public static QuotaDecision allow() {
            return new QuotaDecision(true, 200, "OK", "OK");
        }
    }

    private record UsageTotals(
            long totalRequests,
            long searchRequests,
            long exportRequests,
            long totalBytesOut
    ) {
    }

    private record QuotaPolicy(
            int dailyRequestQuota,
            int dailySearchQuota,
            int dailyExportQuota,
            long bytesOutPerDay,
            int concurrentRequests,
            int requestsPerMinute,
            int burstCapacity,
            int maxResultsPerRequest,
            boolean exportAllowed
    ) {
    }

    private record CustomerEntitlement(
            UUID customerUuid,
            String planId,
            UUID tenantUuid
    ) {
    }

    private enum ApiPlan {
        FREE("free", "Free", 0, 10_000, 8_000, 0, 500_000_000L, 2, 30, 60, 50, false),
        BASIC("basic", "Basic", 4_900, 50_000, 40_000, 200, 2_000_000_000L, 4, 90, 180, 100, true),
        PRO("pro", "Pro", 14_900, 200_000, 160_000, 1_500, 10_000_000_000L, 8, 180, 360, 200, true),
        ENTERPRISE("enterprise", "Enterprise", 49_900, 1_000_000, 900_000, 20_000, 50_000_000_000L, 20, 600, 1_200, 500, true);

        private final String wire;
        private final String displayName;
        private final int monthlyPriceCents;
        private final int dailyRequestQuota;
        private final int dailySearchQuota;
        private final int dailyExportQuota;
        private final long bytesOutPerDay;
        private final int concurrentRequests;
        private final int requestsPerMinute;
        private final int burstCapacity;
        private final int maxResultsPerRequest;
        private final boolean exportAllowed;

        ApiPlan(
                String wire,
                String displayName,
                int monthlyPriceCents,
                int dailyRequestQuota,
                int dailySearchQuota,
                int dailyExportQuota,
                long bytesOutPerDay,
                int concurrentRequests,
                int requestsPerMinute,
                int burstCapacity,
                int maxResultsPerRequest,
                boolean exportAllowed
        ) {
            this.wire = wire;
            this.displayName = displayName;
            this.monthlyPriceCents = monthlyPriceCents;
            this.dailyRequestQuota = dailyRequestQuota;
            this.dailySearchQuota = dailySearchQuota;
            this.dailyExportQuota = dailyExportQuota;
            this.bytesOutPerDay = bytesOutPerDay;
            this.concurrentRequests = concurrentRequests;
            this.requestsPerMinute = requestsPerMinute;
            this.burstCapacity = burstCapacity;
            this.maxResultsPerRequest = maxResultsPerRequest;
            this.exportAllowed = exportAllowed;
        }

        private static ApiPlan fromString(String raw) {
            if (raw == null || raw.isBlank()) {
                return FREE;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (ApiPlan value : values()) {
                if (value.wire.equals(normalized)) {
                    return value;
                }
            }
            throw new IllegalArgumentException("Unsupported plan: " + raw);
        }
    }
}
