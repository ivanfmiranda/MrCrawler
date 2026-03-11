package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.PortalMagicLinkResponse;
import com.example.autocrawlerdatasetgenerator.model.PortalSessionResponse;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class PortalAuthService {
    public static final String PORTAL_SESSION_COOKIE = "PORTAL_SESSION";
    public static final String PORTAL_CSRF_HEADER = "X-CSRF-Token";

    private static final String ACTION_REQUEST_LINK = "request_link";
    private static final String ACTION_CONSUME = "consume";

    private final ApiAccessService apiAccessService;
    private final PortalEmailService emailService;
    private final CrawlerMetrics metrics;
    private final boolean enabled;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean flywayEnabled;
    private final boolean flywayValidateOnMigrate;
    private final boolean flywayBaselineOnMigrate;
    private final boolean autoCreate;
    private final long magicLinkTtlSeconds;
    private final long sessionTtlSeconds;
    private final String magicLinkBaseUrl;
    private final boolean devReturnMagicLink;
    private final long rateWindowSeconds;
    private final int requestLinkMaxPerIp;
    private final int requestLinkMaxPerEmail;
    private final int consumeMaxPerIp;
    private final int consumeMaxPerEmail;
    private final int cleanupRetentionDays;
    private final Set<String> globalAdminEmails;
    private final SecureRandom secureRandom = new SecureRandom();
    private final AtomicBoolean schemaReady = new AtomicBoolean(false);

    public PortalAuthService(
            ApiAccessService apiAccessService,
            PortalEmailService emailService,
            CrawlerMetrics metrics,
            @Value("${crawler.portal.enabled:true}") boolean portalEnabled,
            @Value("${crawler.metadata.enabled:false}") boolean metadataEnabled,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password,
            @Value("${crawler.metadata.flyway-enabled:true}") boolean flywayEnabled,
            @Value("${crawler.metadata.flyway.validate-on-migrate:true}") boolean flywayValidateOnMigrate,
            @Value("${crawler.metadata.flyway.baseline-on-migrate:true}") boolean flywayBaselineOnMigrate,
            @Value("${crawler.metadata.auto-create:${crawler.metadata.auto-create-tables:false}}") boolean autoCreate,
            @Value("${crawler.portal.magic-link-ttl-seconds:900}") long magicLinkTtlSeconds,
            @Value("${crawler.portal.session-ttl-seconds:86400}") long sessionTtlSeconds,
            @Value("${crawler.portal.magic-link-base-url:http://localhost:8080/portal}") String magicLinkBaseUrl,
            @Value("${crawler.portal.dev-return-magic-link:true}") boolean devReturnMagicLink,
            @Value("${crawler.portal.rate-limit.window-seconds:600}") long rateWindowSeconds,
            @Value("${crawler.portal.rate-limit.request-link.max-per-ip:10}") int requestLinkMaxPerIp,
            @Value("${crawler.portal.rate-limit.request-link.max-per-email:5}") int requestLinkMaxPerEmail,
            @Value("${crawler.portal.rate-limit.consume.max-per-ip:20}") int consumeMaxPerIp,
            @Value("${crawler.portal.rate-limit.consume.max-per-email:10}") int consumeMaxPerEmail,
            @Value("${crawler.portal.cleanup.retention-days:7}") int cleanupRetentionDays,
            @Value("${crawler.portal.global-admin-emails:}") String globalAdminEmails
    ) {
        this.apiAccessService = apiAccessService;
        this.emailService = emailService;
        this.metrics = metrics;
        this.enabled = portalEnabled && metadataEnabled && apiAccessService.isEnabled();
        this.jdbcUrl = jdbcUrl == null ? "" : jdbcUrl.trim();
        this.username = username == null ? "" : username;
        this.password = password == null ? "" : password;
        this.flywayEnabled = flywayEnabled;
        this.flywayValidateOnMigrate = flywayValidateOnMigrate;
        this.flywayBaselineOnMigrate = flywayBaselineOnMigrate;
        this.autoCreate = autoCreate;
        this.magicLinkTtlSeconds = Math.max(60L, magicLinkTtlSeconds);
        this.sessionTtlSeconds = Math.max(300L, sessionTtlSeconds);
        this.magicLinkBaseUrl = normalizeBaseUrl(magicLinkBaseUrl, "http://localhost:8080/portal");
        this.devReturnMagicLink = devReturnMagicLink;
        this.rateWindowSeconds = Math.max(60L, rateWindowSeconds);
        this.requestLinkMaxPerIp = Math.max(1, requestLinkMaxPerIp);
        this.requestLinkMaxPerEmail = Math.max(1, requestLinkMaxPerEmail);
        this.consumeMaxPerIp = Math.max(1, consumeMaxPerIp);
        this.consumeMaxPerEmail = Math.max(1, consumeMaxPerEmail);
        this.cleanupRetentionDays = Math.max(1, cleanupRetentionDays);
        this.globalAdminEmails = parseGlobalAdminEmails(globalAdminEmails);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public PortalMagicLinkResponse requestMagicLink(String emailRaw) {
        return requestMagicLink(emailRaw, "unknown", "");
    }

    public PortalMagicLinkResponse requestMagicLink(String emailRaw, String ipRaw, String userAgentRaw) {
        requireEnabled();
        String owner = normalizeOwner(emailRaw);
        if (owner.isBlank()) {
            throw new IllegalArgumentException("email is required.");
        }
        apiAccessService.ensurePortalRbac(owner, isGlobalAdminSeed(owner));
        String ip = normalizeIp(ipRaw);
        String userAgent = normalizeUserAgent(userAgentRaw);
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(magicLinkTtlSeconds);
        String token = generateToken("ml");
        String tokenHash = sha256(token);
        String magicLink = buildMagicLinkUrl(token);

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            if (isRateLimited(
                    conn,
                    ACTION_REQUEST_LINK,
                    owner,
                    ip,
                    now,
                    requestLinkMaxPerIp,
                    requestLinkMaxPerEmail
            )) {
                recordAttempt(conn, ACTION_REQUEST_LINK, owner, ip, false, now);
                metrics.incrementCounter("portal.auth.request_link.rate_limited.total");
                conn.commit();
                throw new PortalRateLimitException("Too many login attempts. Try again in a few minutes.");
            }

            String insert = "insert into portal_magic_link ("
                    + "token_hash, email, created_at, expires_at, consumed_at, ip, user_agent"
                    + ") values (?, ?, ?, ?, null, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(insert)) {
                ps.setString(1, tokenHash);
                ps.setString(2, owner);
                ps.setTimestamp(3, Timestamp.from(now));
                ps.setTimestamp(4, Timestamp.from(expiresAt));
                ps.setString(5, ip);
                ps.setString(6, userAgent);
                ps.executeUpdate();
            }

            boolean emailSent = emailService.sendMagicLink(owner, magicLink, expiresAt);
            boolean success = emailSent || devReturnMagicLink;
            recordAttempt(conn, ACTION_REQUEST_LINK, owner, ip, success, now);
            if (!success) {
                metrics.incrementCounter("portal.auth.request_link.failed.total");
                conn.rollback();
                throw new IllegalStateException("Failed to send magic link email.");
            }
            metrics.incrementCounter("portal.auth.request_link.success.total");
            conn.commit();

            String preview = devReturnMagicLink ? magicLink : null;
            String delivery = emailSent
                    ? (devReturnMagicLink ? "email+dev-preview" : "email")
                    : "dev-preview";
            return new PortalMagicLinkResponse(
                    true,
                    owner,
                    expiresAt.toString(),
                    delivery,
                    preview
            );
        } catch (PortalRateLimitException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            metrics.incrementCounter("portal.auth.request_link.failed.total");
            throw e;
        } catch (IllegalStateException e) {
            metrics.incrementCounter("portal.auth.request_link.failed.total");
            throw e;
        } catch (Exception e) {
            metrics.incrementCounter("portal.auth.request_link.failed.total");
            throw new IllegalStateException("Failed to issue magic link.", e);
        }
    }

    public Optional<PortalSessionResponse> consumeMagicLink(String token) {
        return consumeMagicLinkWithSession(token).map(PortalSessionIssued::session);
    }

    public Optional<PortalSessionIssued> consumeMagicLinkWithSession(String token) {
        return consumeMagicLinkWithSession(token, "unknown", "");
    }

    public Optional<PortalSessionIssued> consumeMagicLinkWithSession(
            String token,
            String ipRaw,
            String userAgentRaw
    ) {
        if (!enabled || token == null || token.isBlank()) {
            return Optional.empty();
        }
        String normalizedToken = token.trim();
        String tokenHash = sha256(normalizedToken);
        String ip = normalizeIp(ipRaw);
        String userAgent = normalizeUserAgent(userAgentRaw);
        Instant now = Instant.now();

        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            if (isRateLimited(conn, ACTION_CONSUME, null, ip, now, consumeMaxPerIp, consumeMaxPerEmail)) {
                recordAttempt(conn, ACTION_CONSUME, null, ip, false, now);
                metrics.incrementCounter("portal.auth.consume.rate_limited.total");
                conn.commit();
                throw new PortalRateLimitException("Too many attempts. Try again in a few minutes.");
            }

            String owner = "";
            Instant expiresAt = null;
            Instant consumedAt = null;
            String select = "select email, expires_at, consumed_at from portal_magic_link where token_hash = ?";
            try (PreparedStatement ps = conn.prepareStatement(select)) {
                ps.setString(1, tokenHash);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        owner = normalizeOwner(rs.getString("email"));
                        expiresAt = toInstant(rs.getTimestamp("expires_at"));
                        consumedAt = toInstant(rs.getTimestamp("consumed_at"));
                    }
                }
            }

            boolean invalid = owner.isBlank()
                    || consumedAt != null
                    || expiresAt == null
                    || now.isAfter(expiresAt);
            if (invalid) {
                recordAttempt(conn, ACTION_CONSUME, null, ip, false, now);
                metrics.incrementCounter("portal.auth.consume.failed.total");
                conn.commit();
                return Optional.empty();
            }

            if (isRateLimited(conn, ACTION_CONSUME, owner, ip, now, consumeMaxPerIp, consumeMaxPerEmail)) {
                recordAttempt(conn, ACTION_CONSUME, owner, ip, false, now);
                metrics.incrementCounter("portal.auth.consume.rate_limited.total");
                conn.commit();
                throw new PortalRateLimitException("Too many attempts. Try again in a few minutes.");
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "update portal_magic_link set consumed_at = ? where token_hash = ? and consumed_at is null")) {
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setString(2, tokenHash);
                if (ps.executeUpdate() <= 0) {
                    recordAttempt(conn, ACTION_CONSUME, owner, ip, false, now);
                    metrics.incrementCounter("portal.auth.consume.failed.total");
                    conn.commit();
                    return Optional.empty();
                }
            }

            String sessionId = generateToken("ps");
            String sessionHash = sha256(sessionId);
            String csrfToken = generateToken("csrf");
            String csrfHash = sha256(csrfToken);
            Instant sessionExpiresAt = now.plusSeconds(sessionTtlSeconds);

            String insert = "insert into portal_session ("
                    + "session_hash, csrf_hash, user_id, created_at, expires_at, last_seen_at, ip, user_agent, revoked_at"
                    + ") values (?, ?, ?, ?, ?, ?, ?, ?, null)";
            try (PreparedStatement ps = conn.prepareStatement(insert)) {
                ps.setString(1, sessionHash);
                ps.setString(2, csrfHash);
                ps.setString(3, owner);
                ps.setTimestamp(4, Timestamp.from(now));
                ps.setTimestamp(5, Timestamp.from(sessionExpiresAt));
                ps.setTimestamp(6, Timestamp.from(now));
                ps.setString(7, ip);
                ps.setString(8, userAgent);
                ps.executeUpdate();
            }

            recordAttempt(conn, ACTION_CONSUME, owner, ip, true, now);
            metrics.incrementCounter("portal.auth.consume.success.total");
            conn.commit();

            ApiAccessService.PortalRbacContext rbac = apiAccessService.ensurePortalRbac(owner, isGlobalAdminSeed(owner));

            return Optional.of(new PortalSessionIssued(
                    sessionId,
                    new PortalSessionResponse(
                            true,
                            owner,
                            rbac.role(),
                            rbac.tenantId(),
                            rbac.globalAdmin(),
                            sessionExpiresAt.toString(),
                            csrfToken
                    )
            ));
        } catch (PortalRateLimitException e) {
            throw e;
        } catch (Exception ignored) {
            metrics.incrementCounter("portal.auth.consume.failed.total");
            return Optional.empty();
        }
    }

    public Optional<PortalSessionResponse> sessionFromCookie(String sessionId) {
        return sessionFromCookie(sessionId, "unknown", "");
    }

    public Optional<PortalSessionResponse> sessionFromCookie(String sessionId, String ipRaw, String userAgentRaw) {
        return loadSession(sessionId, normalizeIp(ipRaw), normalizeUserAgent(userAgentRaw), false);
    }

    public Optional<PortalSessionResponse> sessionFromCookieWithCsrfRefresh(String sessionId) {
        return sessionFromCookieWithCsrfRefresh(sessionId, "unknown", "");
    }

    public Optional<PortalSessionResponse> sessionFromCookieWithCsrfRefresh(
            String sessionId,
            String ipRaw,
            String userAgentRaw
    ) {
        return loadSession(sessionId, normalizeIp(ipRaw), normalizeUserAgent(userAgentRaw), true);
    }

    public boolean validateCsrf(String sessionId, String csrfToken) {
        if (!enabled || sessionId == null || sessionId.isBlank() || csrfToken == null || csrfToken.isBlank()) {
            return false;
        }
        String sessionHash = sha256(sessionId.trim());
        String csrfHash = sha256(csrfToken.trim());
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select 1 from portal_session "
                    + "where session_hash = ? and csrf_hash = ? and revoked_at is null and expires_at > ? limit 1";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, sessionHash);
                ps.setString(2, csrfHash);
                ps.setTimestamp(3, Timestamp.from(now));
                try (ResultSet rs = ps.executeQuery()) {
                    boolean valid = rs.next();
                    metrics.incrementCounter(valid
                            ? "portal.auth.csrf.valid.total"
                            : "portal.auth.csrf.invalid.total");
                    return valid;
                }
            }
        } catch (Exception ignored) {
            metrics.incrementCounter("portal.auth.csrf.invalid.total");
            return false;
        }
    }

    public void logout(String sessionId) {
        if (sessionId == null || sessionId.isBlank() || !enabled) {
            return;
        }
        String sessionHash = sha256(sessionId.trim());
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            try (PreparedStatement ps = conn.prepareStatement(
                    "update portal_session set revoked_at = coalesce(revoked_at, ?) where session_hash = ?")) {
                ps.setTimestamp(1, Timestamp.from(Instant.now()));
                ps.setString(2, sessionHash);
                ps.executeUpdate();
            }
        } catch (Exception ignored) {
        }
    }

    public Duration sessionTtl() {
        return Duration.ofSeconds(sessionTtlSeconds);
    }

    @Scheduled(cron = "${crawler.portal.cleanup.cron:0 15 3 * * *}")
    public void scheduledCleanup() {
        cleanupExpired();
    }

    public int cleanupExpired() {
        if (!enabled) {
            return 0;
        }
        Instant now = Instant.now();
        Instant cleanupCutoff = now.minusSeconds((long) cleanupRetentionDays * 24L * 60L * 60L);
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            int total = 0;
            try (PreparedStatement ps = conn.prepareStatement(
                    "delete from portal_magic_link where expires_at < ? or (consumed_at is not null and consumed_at < ?)")) {
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setTimestamp(2, Timestamp.from(cleanupCutoff));
                total += ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "delete from portal_session where expires_at < ? or (revoked_at is not null and revoked_at < ?)")) {
                ps.setTimestamp(1, Timestamp.from(now));
                ps.setTimestamp(2, Timestamp.from(cleanupCutoff));
                total += ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "delete from portal_auth_attempt where created_at < ?")) {
                ps.setTimestamp(1, Timestamp.from(cleanupCutoff));
                total += ps.executeUpdate();
            }
            return total;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private Optional<PortalSessionResponse> loadSession(
            String sessionId,
            String ip,
            String userAgent,
            boolean refreshCsrf
    ) {
        if (!enabled || sessionId == null || sessionId.isBlank()) {
            return Optional.empty();
        }
        String sessionHash = sha256(sessionId.trim());
        Instant now = Instant.now();
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            conn.setAutoCommit(false);

            String owner = "";
            Instant expiresAt = null;
            Instant revokedAt = null;
            String select = "select user_id, expires_at, revoked_at from portal_session where session_hash = ?";
            try (PreparedStatement ps = conn.prepareStatement(select)) {
                ps.setString(1, sessionHash);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        owner = normalizeOwner(rs.getString("user_id"));
                        expiresAt = toInstant(rs.getTimestamp("expires_at"));
                        revokedAt = toInstant(rs.getTimestamp("revoked_at"));
                    }
                }
            }
            if (owner.isBlank() || revokedAt != null || expiresAt == null || now.isAfter(expiresAt)) {
                if (expiresAt != null && now.isAfter(expiresAt)) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "update portal_session set revoked_at = coalesce(revoked_at, ?) where session_hash = ?")) {
                        ps.setTimestamp(1, Timestamp.from(now));
                        ps.setString(2, sessionHash);
                        ps.executeUpdate();
                    }
                }
                conn.commit();
                return Optional.empty();
            }

            String csrfToken = null;
            if (refreshCsrf) {
                csrfToken = generateToken("csrf");
                try (PreparedStatement ps = conn.prepareStatement(
                        "update portal_session set csrf_hash = ?, last_seen_at = ?, ip = ?, user_agent = ? where session_hash = ?")) {
                    ps.setString(1, sha256(csrfToken));
                    ps.setTimestamp(2, Timestamp.from(now));
                    ps.setString(3, ip);
                    ps.setString(4, userAgent);
                    ps.setString(5, sessionHash);
                    ps.executeUpdate();
                }
            } else {
                try (PreparedStatement ps = conn.prepareStatement(
                        "update portal_session set last_seen_at = ?, ip = ?, user_agent = ? where session_hash = ?")) {
                    ps.setTimestamp(1, Timestamp.from(now));
                    ps.setString(2, ip);
                    ps.setString(3, userAgent);
                    ps.setString(4, sessionHash);
                    ps.executeUpdate();
                }
            }
            conn.commit();
            ApiAccessService.PortalRbacContext rbac = apiAccessService.ensurePortalRbac(owner, isGlobalAdminSeed(owner));
            return Optional.of(new PortalSessionResponse(
                    true,
                    owner,
                    rbac.role(),
                    rbac.tenantId(),
                    rbac.globalAdmin(),
                    expiresAt.toString(),
                    csrfToken
            ));
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private boolean isRateLimited(
            Connection conn,
            String action,
            String email,
            String ip,
            Instant now,
            int maxPerIp,
            int maxPerEmail
    ) throws Exception {
        Instant since = now.minusSeconds(rateWindowSeconds);
        if (ip != null && !ip.isBlank() && maxPerIp > 0) {
            String sql = "select count(*) from portal_auth_attempt where action = ? and ip = ? and created_at >= ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, action);
                ps.setString(2, ip);
                ps.setTimestamp(3, Timestamp.from(since));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getLong(1) >= maxPerIp) {
                        return true;
                    }
                }
            }
        }
        if (email != null && !email.isBlank() && maxPerEmail > 0) {
            String sql = "select count(*) from portal_auth_attempt where action = ? and email = ? and created_at >= ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, action);
                ps.setString(2, normalizeOwner(email));
                ps.setTimestamp(3, Timestamp.from(since));
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() && rs.getLong(1) >= maxPerEmail;
                }
            }
        }
        return false;
    }

    private static void recordAttempt(
            Connection conn,
            String action,
            String email,
            String ip,
            boolean success,
            Instant now
    ) throws Exception {
        String insert = "insert into portal_auth_attempt (action, email, ip, success, created_at) values (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insert)) {
            ps.setString(1, action);
            ps.setString(2, normalizeOwner(email));
            ps.setString(3, normalizeIp(ip));
            ps.setBoolean(4, success);
            ps.setTimestamp(5, Timestamp.from(now));
            ps.executeUpdate();
        }
    }

    private static String generateTokenBody(SecureRandom random) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String generateToken(String prefix) {
        return prefix + "_" + generateTokenBody(secureRandom);
    }

    private String buildMagicLinkUrl(String token) {
        String separator = magicLinkBaseUrl.contains("?") ? "&" : "?";
        return magicLinkBaseUrl + separator + "token=" + token;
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
                "create table if not exists portal_magic_link ("
                        + "id bigserial primary key, "
                        + "token_hash varchar(64) not null unique, "
                        + "email varchar(255) not null, "
                        + "created_at timestamptz not null, "
                        + "expires_at timestamptz not null, "
                        + "consumed_at timestamptz null, "
                        + "ip varchar(128) null, "
                        + "user_agent varchar(512) null"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists portal_session ("
                        + "id bigserial primary key, "
                        + "session_hash varchar(64) not null unique, "
                        + "csrf_hash varchar(64) not null, "
                        + "user_id varchar(255) not null, "
                        + "created_at timestamptz not null, "
                        + "expires_at timestamptz not null, "
                        + "last_seen_at timestamptz not null, "
                        + "ip varchar(128) null, "
                        + "user_agent varchar(512) null, "
                        + "revoked_at timestamptz null"
                        + ")"
        )) {
            ps.execute();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "create table if not exists portal_auth_attempt ("
                        + "id bigserial primary key, "
                        + "action varchar(32) not null, "
                        + "email varchar(255) null, "
                        + "ip varchar(128) null, "
                        + "success boolean not null, "
                        + "created_at timestamptz not null"
                        + ")"
        )) {
            ps.execute();
        }
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(jdbcUrl, username, password);
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new IllegalStateException("Portal is disabled.");
        }
    }

    private boolean isGlobalAdminSeed(String owner) {
        if (owner == null || owner.isBlank() || globalAdminEmails.isEmpty()) {
            return false;
        }
        return globalAdminEmails.contains(owner.trim().toLowerCase(Locale.ROOT));
    }

    private static Set<String> parseGlobalAdminEmails(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> out = new HashSet<>();
        for (String value : raw.split("[,;\\s]+")) {
            if (value == null || value.isBlank()) {
                continue;
            }
            out.add(value.trim().toLowerCase(Locale.ROOT));
        }
        return Set.copyOf(out);
    }

    private static String normalizeOwner(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeIp(String raw) {
        if (raw == null) {
            return "unknown";
        }
        String trimmed = raw.trim();
        if (trimmed.isBlank()) {
            return "unknown";
        }
        return trimmed.length() <= 128 ? trimmed : trimmed.substring(0, 128);
    }

    private static String normalizeUserAgent(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        return trimmed.length() <= 512 ? trimmed : trimmed.substring(0, 512);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static String normalizeBaseUrl(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim().replaceAll("/+$", "");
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
        } catch (Exception ignored) {
            return "";
        }
    }

    public record PortalSessionIssued(
            String sessionId,
            PortalSessionResponse session
    ) {
    }

    public static class PortalRateLimitException extends RuntimeException {
        public PortalRateLimitException(String message) {
            super(message);
        }
    }
}
