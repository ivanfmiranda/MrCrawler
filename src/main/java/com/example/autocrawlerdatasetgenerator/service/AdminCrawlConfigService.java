package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.AdminCrawlConfigPreset;
import com.example.autocrawlerdatasetgenerator.model.AdminCrawlForm;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class AdminCrawlConfigService {
    private final boolean metadataEnabled;
    private final String jdbcUrl;
    private final String username;
    private final String password;
    private final boolean flywayEnabled;
    private final boolean flywayValidateOnMigrate;
    private final boolean flywayBaselineOnMigrate;
    private final boolean autoCreate;
    private final Path fallbackFilePath;
    private final AtomicBoolean schemaReady = new AtomicBoolean(false);
    private final ObjectMapper mapper = new ObjectMapper();
    private final Object fileLock = new Object();

    public AdminCrawlConfigService(
            @Value("${crawler.metadata.enabled:false}") boolean metadataEnabled,
            @Value("${crawler.metadata.jdbc-url:}") String jdbcUrl,
            @Value("${crawler.metadata.username:}") String username,
            @Value("${crawler.metadata.password:}") String password,
            @Value("${crawler.metadata.flyway-enabled:true}") boolean flywayEnabled,
            @Value("${crawler.metadata.flyway.validate-on-migrate:true}") boolean flywayValidateOnMigrate,
            @Value("${crawler.metadata.flyway.baseline-on-migrate:true}") boolean flywayBaselineOnMigrate,
            @Value("${crawler.metadata.auto-create:${crawler.metadata.auto-create-tables:false}}") boolean autoCreate,
            @Value("${admin.crawl-config.file:${ADMIN_CRAWL_CONFIG_FILE:data/admin-crawl-configs.json}}") String fallbackFilePath
    ) {
        this.metadataEnabled = metadataEnabled;
        this.jdbcUrl = normalize(fallbackString(jdbcUrl));
        this.username = normalize(fallbackString(username));
        this.password = fallbackString(password);
        this.flywayEnabled = flywayEnabled;
        this.flywayValidateOnMigrate = flywayValidateOnMigrate;
        this.flywayBaselineOnMigrate = flywayBaselineOnMigrate;
        this.autoCreate = autoCreate;
        this.fallbackFilePath = resolveFallbackFile(fallbackFilePath);
    }

    public List<AdminCrawlConfigPreset> listConfigs() {
        List<AdminCrawlConfigPreset> dbRows = listFromDatabase();
        if (!dbRows.isEmpty()) {
            return dbRows;
        }
        return listFromFile();
    }

    public Optional<AdminCrawlConfigPreset> loadConfig(String configId) {
        String normalizedId = normalize(configId);
        if (normalizedId.isBlank()) {
            return Optional.empty();
        }
        Optional<AdminCrawlConfigPreset> fromDb = loadFromDatabase(normalizedId);
        if (fromDb.isPresent()) {
            return fromDb;
        }
        return loadFromFile(normalizedId);
    }

    public SaveResult saveConfig(String configName, AdminCrawlForm form) {
        String normalizedName = normalizeConfigName(configName);
        if (normalizedName.isBlank()) {
            return SaveResult.error("Informe um nome para salvar a configuracao.");
        }
        AdminCrawlForm normalizedForm = sanitizeForm(form);

        SaveResult db = saveToDatabase(normalizedName, normalizedForm);
        if (db.saved()) {
            return db;
        }
        return saveToFile(normalizedName, normalizedForm);
    }

    private List<AdminCrawlConfigPreset> listFromDatabase() {
        if (!isDbConfigured()) {
            return List.of();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select config_id, config_name, config_json, created_at, updated_at "
                    + "from admin_crawl_config order by updated_at desc, config_name asc";
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                List<AdminCrawlConfigPreset> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new AdminCrawlConfigPreset(
                            toStringSafe(rs.getObject("config_id")),
                            normalize(rs.getString("config_name")),
                            parseForm(rs.getString("config_json")),
                            toIso(rs.getTimestamp("created_at")),
                            toIso(rs.getTimestamp("updated_at"))
                    ));
                }
                return out;
            }
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private Optional<AdminCrawlConfigPreset> loadFromDatabase(String configId) {
        if (!isDbConfigured()) {
            return Optional.empty();
        }
        UUID configUuid = parseUuid(configId);
        if (configUuid == null) {
            return Optional.empty();
        }
        try (Connection conn = openConnection()) {
            ensureSchema(conn);
            String sql = "select config_id, config_name, config_json, created_at, updated_at "
                    + "from admin_crawl_config where config_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, configUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new AdminCrawlConfigPreset(
                            toStringSafe(rs.getObject("config_id")),
                            normalize(rs.getString("config_name")),
                            parseForm(rs.getString("config_json")),
                            toIso(rs.getTimestamp("created_at")),
                            toIso(rs.getTimestamp("updated_at"))
                    ));
                }
            }
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    private SaveResult saveToDatabase(String configName, AdminCrawlForm form) {
        if (!isDbConfigured()) {
            return SaveResult.error("DB disabled");
        }
        try (Connection conn = openConnection()) {
            conn.setAutoCommit(false);
            ensureSchema(conn);
            Instant now = Instant.now();
            UUID configId = UUID.randomUUID();
            String sql = "insert into admin_crawl_config (config_id, config_name, config_json, created_at, updated_at) "
                    + "values (?, ?, ?, ?, ?) "
                    + "on conflict (config_name) do update set "
                    + "config_json = excluded.config_json, "
                    + "updated_at = excluded.updated_at";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setObject(1, configId);
                ps.setString(2, configName);
                ps.setString(3, mapper.writeValueAsString(form == null ? new AdminCrawlForm() : form));
                ps.setTimestamp(4, Timestamp.from(now));
                ps.setTimestamp(5, Timestamp.from(now));
                ps.executeUpdate();
            }

            String readSql = "select config_id, config_name, created_at, updated_at "
                    + "from admin_crawl_config where config_name = ?";
            try (PreparedStatement read = conn.prepareStatement(readSql)) {
                read.setString(1, configName);
                try (ResultSet rs = read.executeQuery()) {
                    if (rs.next()) {
                        conn.commit();
                        return SaveResult.saved(
                                toStringSafe(rs.getObject("config_id")),
                                normalize(rs.getString("config_name"))
                        );
                    }
                }
            }
            conn.rollback();
            return SaveResult.error("Falha ao recuperar configuracao salva.");
        } catch (Exception e) {
            return SaveResult.error("Falha ao salvar no DB: " + normalize(e.getMessage()));
        }
    }

    private List<AdminCrawlConfigPreset> listFromFile() {
        synchronized (fileLock) {
            StoredState state = readState();
            return state.configs().stream()
                    .sorted(Comparator.comparing(StoredConfig::updatedAt).reversed()
                            .thenComparing(StoredConfig::configName, String.CASE_INSENSITIVE_ORDER))
                    .map(entry -> new AdminCrawlConfigPreset(
                            entry.configId(),
                            entry.configName(),
                            sanitizeForm(entry.form()),
                            entry.createdAt(),
                            entry.updatedAt()
                    ))
                    .toList();
        }
    }

    private Optional<AdminCrawlConfigPreset> loadFromFile(String configId) {
        synchronized (fileLock) {
            StoredState state = readState();
            for (StoredConfig config : state.configs()) {
                if (normalize(config.configId()).equalsIgnoreCase(configId)) {
                    return Optional.of(new AdminCrawlConfigPreset(
                            config.configId(),
                            config.configName(),
                            sanitizeForm(config.form()),
                            config.createdAt(),
                            config.updatedAt()
                    ));
                }
            }
            return Optional.empty();
        }
    }

    private SaveResult saveToFile(String configName, AdminCrawlForm form) {
        synchronized (fileLock) {
            try {
                StoredState state = readState();
                List<StoredConfig> out = new ArrayList<>(state.configs());
                Instant now = Instant.now();
                String nowIso = now.toString();
                int existingIndex = -1;
                for (int i = 0; i < out.size(); i++) {
                    StoredConfig item = out.get(i);
                    if (item != null && normalize(item.configName()).equalsIgnoreCase(configName)) {
                        existingIndex = i;
                        break;
                    }
                }
                String configId;
                String createdAt;
                if (existingIndex >= 0) {
                    StoredConfig previous = out.get(existingIndex);
                    configId = normalize(previous.configId());
                    if (configId.isBlank()) {
                        configId = UUID.randomUUID().toString();
                    }
                    createdAt = normalize(previous.createdAt());
                    if (createdAt.isBlank()) {
                        createdAt = nowIso;
                    }
                    out.set(existingIndex, new StoredConfig(configId, configName, sanitizeForm(form), createdAt, nowIso));
                } else {
                    configId = UUID.randomUUID().toString();
                    out.add(new StoredConfig(configId, configName, sanitizeForm(form), nowIso, nowIso));
                }
                writeState(new StoredState(1, out));
                return SaveResult.saved(configId, configName);
            } catch (Exception e) {
                return SaveResult.error("Falha ao salvar configuracao local: " + normalize(e.getMessage()));
            }
        }
    }

    private boolean isDbConfigured() {
        return metadataEnabled && !jdbcUrl.isBlank();
    }

    private Connection openConnection() throws Exception {
        if (username.isBlank()) {
            return DriverManager.getConnection(jdbcUrl);
        }
        return DriverManager.getConnection(jdbcUrl, username, password);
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
            try (PreparedStatement ps = conn.prepareStatement(
                    "create table if not exists admin_crawl_config ("
                            + "config_id uuid primary key, "
                            + "config_name varchar(120) not null unique, "
                            + "config_json text not null, "
                            + "created_at timestamptz not null default now(), "
                            + "updated_at timestamptz not null default now()"
                            + ")"
            )) {
                ps.execute();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "create index if not exists ix_admin_crawl_config_updated_at "
                            + "on admin_crawl_config(updated_at desc, config_name asc)"
            )) {
                ps.execute();
            }
        }
        schemaReady.set(true);
    }

    private StoredState readState() {
        try {
            if (!Files.isRegularFile(fallbackFilePath)) {
                return new StoredState(1, List.of());
            }
            JsonNode root = mapper.readTree(Files.readString(fallbackFilePath, StandardCharsets.UTF_8));
            List<StoredConfig> configs = new ArrayList<>();
            JsonNode list = root.path("configs");
            if (list.isArray()) {
                for (JsonNode node : list) {
                    String configId = normalize(node.path("configId").asText(""));
                    if (configId.isBlank()) {
                        configId = UUID.randomUUID().toString();
                    }
                    String configName = normalizeConfigName(node.path("configName").asText(""));
                    if (configName.isBlank()) {
                        continue;
                    }
                    AdminCrawlForm form = sanitizeForm(parseForm(node.path("form").toString()));
                    String createdAt = normalize(node.path("createdAt").asText(""));
                    String updatedAt = normalize(node.path("updatedAt").asText(""));
                    if (createdAt.isBlank()) {
                        createdAt = Instant.now().toString();
                    }
                    if (updatedAt.isBlank()) {
                        updatedAt = createdAt;
                    }
                    configs.add(new StoredConfig(configId, configName, form, createdAt, updatedAt));
                }
            }
            return new StoredState(1, configs);
        } catch (Exception ignored) {
            return new StoredState(1, List.of());
        }
    }

    private void writeState(StoredState state) throws Exception {
        Path parent = fallbackFilePath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", 1);
        root.put("configs", state.configs());
        Files.writeString(
                fallbackFilePath,
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root),
                StandardCharsets.UTF_8
        );
    }

    private AdminCrawlForm parseForm(String rawJson) {
        try {
            if (rawJson == null || rawJson.isBlank()) {
                return new AdminCrawlForm();
            }
            return sanitizeForm(mapper.readValue(rawJson, AdminCrawlForm.class));
        } catch (Exception ignored) {
            return new AdminCrawlForm();
        }
    }

    private AdminCrawlForm sanitizeForm(AdminCrawlForm input) {
        AdminCrawlForm safe = new AdminCrawlForm();
        if (input == null) {
            return safe;
        }
        safe.setTerms(normalize(input.getTerms()));
        safe.setSeeds(normalize(input.getSeeds()));
        safe.setDatasetName(normalize(input.getDatasetName()));
        safe.setDatasetOwner(normalize(input.getDatasetOwner()));
        safe.setOutputPath(normalize(input.getOutputPath()));
        safe.setMaxPages(Math.max(1, input.getMaxPages()));
        safe.setMaxDepth(Math.max(0, input.getMaxDepth()));
        safe.setDelayMs(Math.max(0, input.getDelayMs()));
        safe.setMaxRetries(Math.max(0, input.getMaxRetries()));
        safe.setSameHostOnly(input.isSameHostOnly());
        safe.setUseSitemaps(input.isUseSitemaps());
        safe.setEnforceQualityGate(input.isEnforceQualityGate());
        safe.setExtractors(normalize(input.getExtractors()));
        safe.setAllowedPathPrefixes(normalize(input.getAllowedPathPrefixes()));
        safe.setBlockedPathPrefixes(normalize(input.getBlockedPathPrefixes()));
        safe.setCrawlMode(normalize(input.getCrawlMode()));
        safe.setMaxProductCandidates(Math.max(1, input.getMaxProductCandidates()));
        safe.setMaxProductDetails(Math.max(1, input.getMaxProductDetails()));
        safe.setIncludeTermBank(input.isIncludeTermBank());
        safe.setCrawlProfile(normalize(input.getCrawlProfile()));
        safe.setTarget(normalize(input.getTarget()));
        safe.setDatasetKey(normalize(input.getDatasetKey()));
        safe.setStateNamespaceMode(normalize(input.getStateNamespaceMode()));
        safe.setStateDir(normalize(input.getStateDir()));
        safe.setPersistState(input.isPersistState());
        safe.setResumeCrawl(input.isResumeCrawl());
        return safe;
    }

    private static String normalizeConfigName(String value) {
        String out = normalize(value);
        if (out.length() > 120) {
            out = out.substring(0, 120).trim();
        }
        return out;
    }

    private static Path resolveFallbackFile(String rawPath) {
        String value = normalize(rawPath);
        Path candidate = value.isBlank() ? Path.of("data", "admin-crawl-configs.json") : Path.of(value);
        if (!candidate.isAbsolute()) {
            candidate = Path.of("").toAbsolutePath().normalize().resolve(candidate).normalize();
        }
        return candidate;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    private static String fallbackString(String value) {
        return value == null ? "" : value;
    }

    private static String toIso(Timestamp ts) {
        return ts == null ? "" : ts.toInstant().toString();
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(normalize(value));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String toStringSafe(Object value) {
        return value == null ? "" : value.toString();
    }

    public record SaveResult(
            boolean saved,
            String configId,
            String configName,
            String message
    ) {
        static SaveResult saved(String configId, String configName) {
            return new SaveResult(true, normalize(configId), normalize(configName), "");
        }

        static SaveResult error(String message) {
            return new SaveResult(false, "", "", normalize(message));
        }
    }

    private record StoredState(
            int schemaVersion,
            List<StoredConfig> configs
    ) {
    }

    private record StoredConfig(
            String configId,
            String configName,
            AdminCrawlForm form,
            String createdAt,
            String updatedAt
    ) {
    }
}
