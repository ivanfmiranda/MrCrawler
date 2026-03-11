package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.SourceComplianceSnapshot;
import com.example.autocrawlerdatasetgenerator.model.SourcePolicySummary;
import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewRequest;
import com.example.autocrawlerdatasetgenerator.model.SourceOnboardingPreviewResult;
import com.example.autocrawlerdatasetgenerator.model.SourcePolicyUpsertRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class SourceRegistryService {
    private final ObjectMapper mapper = new ObjectMapper();
    private final boolean enabled;
    private final boolean strictMode;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean flywayEnabled;
    private final boolean flywayValidateOnMigrate;
    private final boolean flywayBaselineOnMigrate;
    private final boolean autoCreate;
    private final int safeMaxPagesPerHost;
    private final int safeMinDelayMs;
    private final int safeMaxRunningPerTenant;
    private final boolean safeForceSameHostOnly;
    private final int snapshotFetchTimeoutMs;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final AtomicBoolean schemaReady = new AtomicBoolean(false);

    public SourceRegistryService(
            @Value("${crawler.compliance.enabled:true}") boolean complianceEnabled,
            @Value("${crawler.compliance.strict-source-registry:false}") boolean strictMode,
            @Value("${crawler.metadata.enabled:false}") boolean metadataEnabled,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password,
            @Value("${crawler.metadata.flyway-enabled:true}") boolean flywayEnabled,
            @Value("${crawler.metadata.flyway.validate-on-migrate:true}") boolean flywayValidateOnMigrate,
            @Value("${crawler.metadata.flyway.baseline-on-migrate:true}") boolean flywayBaselineOnMigrate,
            @Value("${crawler.metadata.auto-create:${crawler.metadata.auto-create-tables:false}}") boolean autoCreate,
            @Value("${crawler.guardrails.safe-prod.max-pages-per-host:800}") int safeMaxPagesPerHost,
            @Value("${crawler.guardrails.safe-prod.min-delay-ms:700}") int safeMinDelayMs,
            @Value("${crawler.job-queue.max-running-per-tenant:1}") int safeMaxRunningPerTenant,
            @Value("${crawler.guardrails.safe-prod.force-same-host-only:true}") boolean safeForceSameHostOnly,
            @Value("${crawler.compliance.snapshot.fetch-timeout-ms:6000}") int snapshotFetchTimeoutMs
    ) {
        this.enabled = complianceEnabled && metadataEnabled;
        this.strictMode = strictMode;
        this.jdbcUrl = jdbcUrl == null ? "" : jdbcUrl;
        this.username = username == null ? "" : username;
        this.password = password == null ? "" : password;
        this.flywayEnabled = flywayEnabled;
        this.flywayValidateOnMigrate = flywayValidateOnMigrate;
        this.flywayBaselineOnMigrate = flywayBaselineOnMigrate;
        this.autoCreate = autoCreate;
        this.safeMaxPagesPerHost = Math.max(1, safeMaxPagesPerHost);
        this.safeMinDelayMs = Math.max(0, safeMinDelayMs);
        this.safeMaxRunningPerTenant = Math.max(1, safeMaxRunningPerTenant);
        this.safeForceSameHostOnly = safeForceSameHostOnly;
        this.snapshotFetchTimeoutMs = Math.max(1000, snapshotFetchTimeoutMs);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isStrictMode() {
        return strictMode;
    }

    public SourcePolicySummary upsertPolicy(SourcePolicyUpsertRequest request) {
        requireEnabled();
        if (request == null || request.getHost() == null || request.getHost().isBlank()) {
            throw new IllegalArgumentException("host is required.");
        }
        String host = normalizeHost(request.getHost());
        String sourceTermsUrl = normalizeOptional(request.getSourceTermsUrl());
        String sourceAttribution = normalizeOptional(request.getSourceAttribution());
        String tosUrl = normalizeOptional(request.getTosUrl());
        boolean requestedAllowCrawl = request.getAllowCrawl() != null && request.getAllowCrawl();
        boolean requireRobots = request.getRequireRobots() == null || request.getRequireRobots();
        String legalBasis = normalizeOptional(request.getLegalBasis());
        String takedownStatus = normalizeTakedownStatus(request.getTakedownStatus());
        String notes = normalizeOptional(request.getNotes());
        if (requestedAllowCrawl) {
            validateAllowCrawlCompliance(host, sourceTermsUrl, sourceAttribution, tosUrl, legalBasis);
        }
        boolean allowCrawl = requestedAllowCrawl;
        if ("REQUESTED".equals(takedownStatus) || "ACTIVE".equals(takedownStatus)) {
            allowCrawl = false;
        }
        Instant now = Instant.now();

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "insert into source_registry ("
                    + "host, source_terms_url, source_attribution, tos_url, allow_crawl, require_robots, legal_basis, "
                    + "takedown_status, takedown_requested_at, takedown_resolved_at, notes, created_at, updated_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "on conflict (host) do update set "
                    + "source_terms_url = excluded.source_terms_url, "
                    + "source_attribution = excluded.source_attribution, "
                    + "tos_url = excluded.tos_url, "
                    + "allow_crawl = excluded.allow_crawl, "
                    + "require_robots = excluded.require_robots, "
                    + "legal_basis = excluded.legal_basis, "
                    + "takedown_status = excluded.takedown_status, "
                    + "takedown_requested_at = excluded.takedown_requested_at, "
                    + "takedown_resolved_at = excluded.takedown_resolved_at, "
                    + "notes = excluded.notes, "
                    + "updated_at = excluded.updated_at";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, host);
                ps.setString(2, sourceTermsUrl);
                ps.setString(3, sourceAttribution);
                ps.setString(4, tosUrl);
                ps.setBoolean(5, allowCrawl);
                ps.setBoolean(6, requireRobots);
                ps.setString(7, legalBasis);
                ps.setString(8, takedownStatus);
                if ("REQUESTED".equals(takedownStatus) || "ACTIVE".equals(takedownStatus)) {
                    ps.setTimestamp(9, Timestamp.from(now));
                    ps.setNull(10, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
                } else if ("RESOLVED".equals(takedownStatus)) {
                    ps.setNull(9, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
                    ps.setTimestamp(10, Timestamp.from(now));
                } else {
                    ps.setNull(9, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
                    ps.setNull(10, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
                }
                ps.setString(11, notes);
                ps.setTimestamp(12, Timestamp.from(now));
                ps.setTimestamp(13, Timestamp.from(now));
                ps.executeUpdate();
            }
            return policyByHost(host).orElseThrow();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to upsert source policy: " + e.getMessage(), e);
        }
    }

    public List<SourcePolicySummary> listPolicies() {
        if (!enabled) {
            return List.of();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select host, source_terms_url, source_attribution, tos_url, allow_crawl, require_robots, "
                    + "legal_basis, takedown_status, takedown_requested_at, takedown_resolved_at, notes, updated_at "
                    + "from source_registry order by host asc";
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                List<SourcePolicySummary> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(mapPolicy(rs));
                }
                return out;
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    public Optional<SourcePolicySummary> policyByHost(String hostRaw) {
        if (!enabled || hostRaw == null || hostRaw.isBlank()) {
            return Optional.empty();
        }
        String host = normalizeHost(hostRaw);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select host, source_terms_url, source_attribution, tos_url, allow_crawl, require_robots, "
                    + "legal_basis, takedown_status, takedown_requested_at, takedown_resolved_at, notes, updated_at "
                    + "from source_registry where host = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, host);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapPolicy(rs));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public boolean isHostAllowed(String hostRaw) {
        if (!enabled || hostRaw == null || hostRaw.isBlank()) {
            return true;
        }
        Optional<SourcePolicySummary> policy = policyByHost(hostRaw);
        if (policy.isEmpty()) {
            return !strictMode;
        }
        SourcePolicySummary value = policy.get();
        String takedown = normalizeTakedownStatus(value.takedownStatus());
        if ("REQUESTED".equals(takedown) || "ACTIVE".equals(takedown)) {
            return false;
        }
        return value.allowCrawl();
    }

    public boolean shouldRequireRobots(String hostRaw) {
        if (!enabled || hostRaw == null || hostRaw.isBlank()) {
            return true;
        }
        return policyByHost(hostRaw).map(SourcePolicySummary::requireRobots).orElse(true);
    }

    public SourceOnboardingPreviewResult previewOnboarding(SourceOnboardingPreviewRequest request) {
        if (request == null || request.getHost() == null || request.getHost().isBlank()) {
            throw new IllegalArgumentException("host is required.");
        }
        String host = normalizeHost(request.getHost());
        String sourceTermsUrl = normalizeOptional(request.getSourceTermsUrl());
        String sourceAttribution = normalizeOptional(request.getSourceAttribution());
        String tosUrl = normalizeOptional(request.getTosUrl());
        String legalBasis = normalizeOptional(request.getLegalBasis());

        boolean allowCrawl = request.getAllowCrawl() != null && request.getAllowCrawl();
        boolean requireRobots = request.getRequireRobots() == null || request.getRequireRobots();
        int requestedMaxPagesPerHost = request.getRequestedMaxPagesPerHost() == null
                ? safeMaxPagesPerHost
                : Math.max(1, request.getRequestedMaxPagesPerHost());
        int requestedDelayMs = request.getRequestedDelayMs() == null
                ? safeMinDelayMs
                : Math.max(0, request.getRequestedDelayMs());
        int requestedMaxRunningPerTenant = request.getRequestedMaxRunningPerTenant() == null
                ? safeMaxRunningPerTenant
                : Math.max(1, request.getRequestedMaxRunningPerTenant());

        List<String> issues = new ArrayList<>();
        List<String> recommendations = new ArrayList<>();

        if (allowCrawl) {
            if (sourceAttribution == null) {
                issues.add("sourceAttribution is required when allowCrawl=true.");
            }
            if (legalBasis == null) {
                issues.add("legalBasis is required when allowCrawl=true.");
            }
            if (sourceTermsUrl == null && tosUrl == null) {
                issues.add("sourceTermsUrl or tosUrl is required when allowCrawl=true.");
            }
        } else {
            recommendations.add("Enable allowCrawl only after legal/compliance validation.");
        }

        if (!requireRobots) {
            recommendations.add("Prefer requireRobots=true to reduce compliance risk.");
        }
        if (requestedDelayMs < safeMinDelayMs) {
            issues.add("requestedDelayMs below safe minimum (" + safeMinDelayMs + "ms).");
        }
        if (requestedMaxPagesPerHost > safeMaxPagesPerHost) {
            issues.add("requestedMaxPagesPerHost above safe threshold (" + safeMaxPagesPerHost + ").");
        }
        if (requestedMaxRunningPerTenant > safeMaxRunningPerTenant) {
            issues.add("requestedMaxRunningPerTenant above safe threshold (" + safeMaxRunningPerTenant + ").");
        }
        if (safeForceSameHostOnly) {
            recommendations.add("Keep sameHostOnly=true for this source in safe-prod.");
        }

        boolean complianceReady = issues.stream().noneMatch(s -> s.contains("required"));
        boolean safeLimitsReady = issues.stream().noneMatch(s -> s.contains("safe"));

        Map<String, Object> suggestedPolicy = new LinkedHashMap<>();
        suggestedPolicy.put("host", host);
        suggestedPolicy.put("allowCrawl", allowCrawl && complianceReady);
        suggestedPolicy.put("requireRobots", true);
        suggestedPolicy.put("sourceTermsUrl", sourceTermsUrl);
        suggestedPolicy.put("sourceAttribution", sourceAttribution);
        suggestedPolicy.put("tosUrl", tosUrl);
        suggestedPolicy.put("legalBasis", legalBasis == null ? "contract" : legalBasis);

        Map<String, Object> suggestedLimits = new LinkedHashMap<>();
        suggestedLimits.put("maxPagesPerHost", Math.min(requestedMaxPagesPerHost, safeMaxPagesPerHost));
        suggestedLimits.put("delayMs", Math.max(requestedDelayMs, safeMinDelayMs));
        suggestedLimits.put("maxRunningPerTenant", Math.min(requestedMaxRunningPerTenant, safeMaxRunningPerTenant));
        suggestedLimits.put("sameHostOnly", safeForceSameHostOnly);

        if (issues.isEmpty()) {
            recommendations.add("Source is ready for onboarding in safe-prod profile.");
        }

        return new SourceOnboardingPreviewResult(
                host,
                complianceReady,
                safeLimitsReady,
                List.copyOf(issues),
                List.copyOf(recommendations),
                suggestedPolicy,
                suggestedLimits
        );
    }

    public void captureRunComplianceSnapshots(String runId, List<String> seedUrls, String userAgent) {
        if (!enabled || runId == null || runId.isBlank()) {
            return;
        }
        Set<String> hosts = extractHosts(seedUrls);
        if (hosts.isEmpty()) {
            return;
        }

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            for (String host : hosts) {
                SourcePolicySummary policy = policyByHost(conn, host).orElse(defaultPolicy(host));
                String policyJson = toPolicyJson(policy);
                insertSnapshot(
                        conn,
                        runId,
                        host,
                        "POLICY",
                        null,
                        policyJson,
                        null,
                        null,
                        null
                );

                String robotsUrl = "https://" + host + "/robots.txt";
                fetchAndInsertSnapshot(conn, runId, host, "ROBOTS_TXT", robotsUrl, userAgent);

                if (policy.sourceTermsUrl() != null && !policy.sourceTermsUrl().isBlank()) {
                    fetchAndInsertSnapshot(conn, runId, host, "SOURCE_TERMS", policy.sourceTermsUrl(), userAgent);
                }
                if (policy.tosUrl() != null && !policy.tosUrl().isBlank()
                        && (policy.sourceTermsUrl() == null || !policy.tosUrl().equalsIgnoreCase(policy.sourceTermsUrl()))) {
                    fetchAndInsertSnapshot(conn, runId, host, "TOS", policy.tosUrl(), userAgent);
                }
            }
        } catch (Exception ignored) {
        }
    }

    public List<SourceComplianceSnapshot> listRunSnapshots(String runId, int limit) {
        if (!enabled || runId == null || runId.isBlank()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(1000, limit));
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select id, run_id, host, snapshot_type, source_url, policy_json, http_status, "
                    + "content_sha256, content_excerpt, captured_at "
                    + "from source_compliance_snapshot where run_id = ? order by id desc limit ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, java.util.UUID.fromString(runId.trim()));
                ps.setInt(2, safeLimit);
                try (ResultSet rs = ps.executeQuery()) {
                    List<SourceComplianceSnapshot> out = new ArrayList<>();
                    while (rs.next()) {
                        out.add(new SourceComplianceSnapshot(
                                rs.getLong("id"),
                                toStringSafe(rs.getObject("run_id")),
                                rs.getString("host"),
                                rs.getString("snapshot_type"),
                                rs.getString("source_url"),
                                rs.getString("policy_json"),
                                toIntOrNull(rs, "http_status"),
                                rs.getString("content_sha256"),
                                rs.getString("content_excerpt"),
                                toIso(rs.getTimestamp("captured_at"))
                        ));
                    }
                    return out;
                }
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private Optional<SourcePolicySummary> policyByHost(Connection conn, String host) throws Exception {
        if (host == null || host.isBlank()) {
            return Optional.empty();
        }
        String sql = "select host, source_terms_url, source_attribution, tos_url, allow_crawl, require_robots, "
                + "legal_basis, takedown_status, takedown_requested_at, takedown_resolved_at, notes, updated_at "
                + "from source_registry where host = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, host);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapPolicy(rs));
            }
        }
    }

    private void fetchAndInsertSnapshot(
            Connection conn,
            String runId,
            String host,
            String snapshotType,
            String sourceUrl,
            String userAgent
    ) {
        HttpSnapshot fetch = fetchHttp(sourceUrl, userAgent);
        String sha = fetch.body == null ? null : sha256(fetch.body);
        String excerpt = fetch.body == null ? null : abbreviate(fetch.body, 4000);
        insertSnapshot(
                conn,
                runId,
                host,
                snapshotType,
                sourceUrl,
                null,
                fetch.statusCode,
                sha,
                excerpt
        );
    }

    private HttpSnapshot fetchHttp(String sourceUrl, String userAgent) {
        if (sourceUrl == null || sourceUrl.isBlank()) {
            return HttpSnapshot.failed();
        }
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(sourceUrl.trim()))
                    .GET()
                    .timeout(java.time.Duration.ofMillis(snapshotFetchTimeoutMs))
                    .header("Accept", "text/plain,text/html;q=0.9,*/*;q=0.8");
            if (userAgent != null && !userAgent.isBlank()) {
                builder.header("User-Agent", userAgent);
            }
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new HttpSnapshot(response.statusCode(), response.body());
        } catch (Exception ignored) {
            return HttpSnapshot.failed();
        }
    }

    private void insertSnapshot(
            Connection conn,
            String runId,
            String host,
            String snapshotType,
            String sourceUrl,
            String policyJson,
            Integer httpStatus,
            String contentSha256,
            String contentExcerpt
    ) {
        try (PreparedStatement ps = conn.prepareStatement(
                "insert into source_compliance_snapshot ("
                        + "run_id, host, snapshot_type, source_url, policy_json, http_status, content_sha256, content_excerpt, captured_at"
                        + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?)"
        )) {
            ps.setObject(1, java.util.UUID.fromString(runId.trim()));
            ps.setString(2, normalizeHost(host));
            ps.setString(3, snapshotType == null ? "UNKNOWN" : snapshotType.trim().toUpperCase(Locale.ROOT));
            ps.setString(4, normalizeOptional(sourceUrl));
            ps.setString(5, normalizeOptional(policyJson));
            if (httpStatus == null) {
                ps.setNull(6, java.sql.Types.INTEGER);
            } else {
                ps.setInt(6, httpStatus);
            }
            ps.setString(7, normalizeOptional(contentSha256));
            ps.setString(8, normalizeOptional(contentExcerpt));
            ps.setTimestamp(9, Timestamp.from(Instant.now()));
            ps.executeUpdate();
        } catch (Exception ignored) {
        }
    }

    private String toPolicyJson(SourcePolicySummary policy) {
        if (policy == null) {
            return "{}";
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("host", policy.host());
        out.put("allowCrawl", policy.allowCrawl());
        out.put("requireRobots", policy.requireRobots());
        out.put("legalBasis", policy.legalBasis());
        out.put("sourceTermsUrl", policy.sourceTermsUrl());
        out.put("tosUrl", policy.tosUrl());
        out.put("sourceAttribution", policy.sourceAttribution());
        out.put("takedownStatus", policy.takedownStatus());
        out.put("updatedAt", policy.updatedAt());
        try {
            return mapper.writeValueAsString(out);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static SourcePolicySummary defaultPolicy(String host) {
        return new SourcePolicySummary(
                normalizeHost(host),
                null,
                null,
                null,
                false,
                true,
                null,
                "NONE",
                null,
                null,
                null,
                null
        );
    }

    private static Set<String> extractHosts(List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            return Set.of();
        }
        Set<String> hosts = new HashSet<>();
        for (String url : urls) {
            if (url == null || url.isBlank()) {
                continue;
            }
            try {
                URI uri = URI.create(url.trim());
                String host = normalizeHost(uri.getHost());
                if (!host.isBlank()) {
                    hosts.add(host);
                }
            } catch (Exception ignored) {
                String host = normalizeHost(url);
                if (!host.isBlank()) {
                    hosts.add(host);
                }
            }
        }
        return hosts;
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String abbreviate(String raw, int maxChars) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() <= maxChars) {
            return trimmed;
        }
        return trimmed.substring(0, Math.max(0, maxChars));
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
                "create table if not exists source_registry ("
                        + "id bigserial primary key, "
                        + "host varchar(255) not null unique, "
                        + "source_terms_url text null, "
                        + "source_attribution text null, "
                        + "tos_url text null, "
                        + "allow_crawl boolean not null default false, "
                        + "require_robots boolean not null default true, "
                        + "legal_basis varchar(64) null, "
                        + "takedown_status varchar(32) not null default 'NONE', "
                        + "takedown_requested_at timestamptz null, "
                        + "takedown_resolved_at timestamptz null, "
                        + "notes text null, "
                        + "created_at timestamptz not null default now(), "
                        + "updated_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists source_compliance_snapshot ("
                        + "id bigserial primary key, "
                        + "run_id uuid not null references crawl_run(run_id) on delete cascade, "
                        + "host varchar(255) not null, "
                        + "snapshot_type varchar(32) not null, "
                        + "source_url text null, "
                        + "policy_json text null, "
                        + "http_status integer null, "
                        + "content_sha256 varchar(64) null, "
                        + "content_excerpt text null, "
                        + "captured_at timestamptz not null default now()"
                        + ")"
        )) {
            ps.execute();
        }
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    private static void validateAllowCrawlCompliance(
            String host,
            String sourceTermsUrl,
            String sourceAttribution,
            String tosUrl,
            String legalBasis
    ) {
        List<String> missing = new ArrayList<>();
        if (sourceAttribution == null) {
            missing.add("sourceAttribution");
        }
        if (legalBasis == null) {
            missing.add("legalBasis");
        }
        if (sourceTermsUrl == null && tosUrl == null) {
            missing.add("sourceTermsUrl|tosUrl");
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "Compliance fields required for allowCrawl=true on host " + host + ": " + String.join(", ", missing)
            );
        }
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new IllegalStateException("Source registry is disabled.");
        }
    }

    private static SourcePolicySummary mapPolicy(ResultSet rs) throws Exception {
        return new SourcePolicySummary(
                rs.getString("host"),
                rs.getString("source_terms_url"),
                rs.getString("source_attribution"),
                rs.getString("tos_url"),
                rs.getBoolean("allow_crawl"),
                rs.getBoolean("require_robots"),
                rs.getString("legal_basis"),
                rs.getString("takedown_status"),
                toIso(rs.getTimestamp("takedown_requested_at")),
                toIso(rs.getTimestamp("takedown_resolved_at")),
                rs.getString("notes"),
                toIso(rs.getTimestamp("updated_at"))
        );
    }

    private static String normalizeHost(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replaceAll("^https?://", "").replaceAll("/.*$", "");
    }

    private static String normalizeOptional(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isBlank() ? null : trimmed;
    }

    private static String normalizeTakedownStatus(String raw) {
        String normalized = normalizeOptional(raw);
        if (normalized == null) {
            return "NONE";
        }
        return switch (normalized.toUpperCase(Locale.ROOT)) {
            case "REQUESTED", "ACTIVE", "RESOLVED", "NONE" -> normalized.toUpperCase(Locale.ROOT);
            default -> "NONE";
        };
    }

    private static String toIso(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().toString();
    }

    private static Integer toIntOrNull(ResultSet rs, String column) throws Exception {
        int value = rs.getInt(column);
        if (rs.wasNull()) {
            return null;
        }
        return value;
    }

    private static String toStringSafe(Object value) {
        return value == null ? "" : value.toString();
    }

    private record HttpSnapshot(int statusCode, String body) {
        static HttpSnapshot failed() {
            return new HttpSnapshot(0, "");
        }
    }
}
