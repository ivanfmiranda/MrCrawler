package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.AdminDatasetCatalogRow;
import com.example.autocrawlerdatasetgenerator.model.AdminDatasetRegistryGroup;
import com.example.autocrawlerdatasetgenerator.model.AdminDatasetRegistryVersionRow;
import com.example.autocrawlerdatasetgenerator.model.AdminRunViewRow;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import com.example.autocrawlerdatasetgenerator.model.RunProductCandidateSample;
import com.example.autocrawlerdatasetgenerator.model.RunProductExtractedSample;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.dataset.DatasetTextHeuristics;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class AdminArtifactViewService {
    private static final Pattern DATASET_FILE_PATTERN = Pattern.compile("(?i)^(.+)-v\\d{4}(?:\\..+)?\\.jsonl$");
    private static final Pattern DATASET_VERSION_PATTERN = Pattern.compile("(?i)^.+-v(\\d{4})(?:\\..+)?\\.jsonl$");
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"
    );
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "PRODUCT", "CATEGORY", "ARTICLE", "NAV", "FOOTER", "LEGAL", "CART_CHECKOUT", "NOISE", "UNKNOWN"
    );

    private final ObjectMapper mapper = new ObjectMapper();
    private final Path projectRoot = Path.of("").toAbsolutePath().normalize();
    private final Path datasetsRoot = projectRoot.resolve("datasets").normalize();
    private final Path reportsRoot = projectRoot.resolve("reports").normalize();
    private final CrawlMetadataService metadataService;
    private final DatasetsSourceMode datasetsSourceMode;
    private final boolean allowFallbackOnEmpty;

    public AdminArtifactViewService(
            CrawlMetadataService metadataService,
            @Value("${crawler.admin.datasets.source:db_first}") String datasetsSource,
            @Value("${crawler.admin.datasets.allow-fallback-on-empty:false}") boolean allowFallbackOnEmpty
    ) {
        this.metadataService = metadataService;
        this.datasetsSourceMode = DatasetsSourceMode.fromRaw(datasetsSource);
        this.allowFallbackOnEmpty = allowFallbackOnEmpty;
    }

    public List<AdminRunViewRow> listRunRows(String datasetFilter, String statusFilter, int limit) {
        int safeLimit = Math.max(1, Math.min(1000, limit));
        List<AdminRunViewRow> out = new ArrayList<>();
        for (Path manifestPath : listManifestPaths()) {
            Optional<AdminRunViewRow> rowOpt = manifestToRunRow(manifestPath);
            if (rowOpt.isEmpty()) {
                continue;
            }
            AdminRunViewRow row = rowOpt.get();
            if (!matchesRunFilters(row, datasetFilter, statusFilter)) {
                continue;
            }
            out.add(row);
            if (out.size() >= safeLimit) {
                break;
            }
        }
        return out;
    }

    public List<AdminRunViewRow> mergeWithMetadataRuns(
            List<AdminRunViewRow> fileRows,
            List<CrawlRunSummary> metadataRuns,
            int limit
    ) {
        int safeLimit = Math.max(1, Math.min(1000, limit));
        LinkedHashMap<String, AdminRunViewRow> merged = new LinkedHashMap<>();
        if (fileRows != null) {
            for (AdminRunViewRow row : fileRows) {
                if (row == null) {
                    continue;
                }
                merged.put(runKey(row.runId(), row.outputPath(), row.datasetVersion()), row);
            }
        }

        if (metadataRuns != null) {
            for (CrawlRunSummary run : metadataRuns) {
                if (run == null) {
                    continue;
                }
                AdminRunViewRow row = new AdminRunViewRow(
                        safe(run.runId()),
                        safe(run.datasetName()),
                        Math.max(0, run.datasetVersion()),
                        "",
                        normalizeStatus(run.status()),
                        safe(run.startedAt()),
                        firstNonBlank(run.finishedAt(), run.stoppedAt()),
                        Math.max(0, run.pagesFetched()),
                        Math.max(0, run.chunksWritten()),
                        "",
                        "",
                        null,
                        null,
                        safe(run.outputPath()),
                        "",
                        "",
                        isUuid(run.runId()),
                        false
                );
                String key = runKey(row.runId(), row.outputPath(), row.datasetVersion());
                merged.putIfAbsent(key, row);
            }
        }

        return merged.values().stream()
                .sorted(Comparator.comparing(AdminArtifactViewService::sortInstantForRun).reversed())
                .limit(safeLimit)
                .toList();
    }

    public String datasetsSourceMode() {
        return datasetsSourceMode.value;
    }

    public boolean allowFallbackOnEmpty() {
        return allowFallbackOnEmpty;
    }

    public CrawlMetadataService.DatasetRegistryAvailability datasetRegistryAvailability() {
        if (metadataService == null) {
            return new CrawlMetadataService.DatasetRegistryAvailability(false, false, 0L, "metadata_service_missing");
        }
        return metadataService.datasetRegistryAvailability();
    }

    public List<AdminDatasetCatalogRow> listDatasetRows(
            String datasetNameFilter,
            String modeFilter,
            String contentTypeFilter,
            Boolean hasPartNumberFilter,
            double minScore,
            int limit
    ) {
        if (datasetsSourceMode == DatasetsSourceMode.FS_ONLY) {
            return listDatasetRowsFromFilesystem(
                    datasetNameFilter,
                    modeFilter,
                    contentTypeFilter,
                    hasPartNumberFilter,
                    minScore,
                    limit
            );
        }
        CrawlMetadataService.DatasetRegistryAvailability availability = datasetRegistryAvailability();
        if (!availability.reachable()) {
            return datasetsSourceMode == DatasetsSourceMode.DB_FIRST
                    ? listDatasetRowsFromFilesystem(
                    datasetNameFilter,
                    modeFilter,
                    contentTypeFilter,
                    hasPartNumberFilter,
                    minScore,
                    limit
            )
                    : List.of();
        }
        List<AdminDatasetCatalogRow> metadataRows = listDatasetRowsFromMetadata(
                datasetNameFilter,
                modeFilter,
                contentTypeFilter,
                hasPartNumberFilter,
                minScore,
                limit
        );
        if (!metadataRows.isEmpty()) {
            return metadataRows;
        }
        if (datasetsSourceMode == DatasetsSourceMode.DB_ONLY) {
            return metadataRows;
        }
        if (allowFallbackOnEmpty && availability.isEmpty()) {
            return listDatasetRowsFromFilesystem(
                    datasetNameFilter,
                    modeFilter,
                    contentTypeFilter,
                    hasPartNumberFilter,
                    minScore,
                    limit
            );
        }
        return metadataRows;
    }

    private List<AdminDatasetCatalogRow> listDatasetRowsFromMetadata(
            String datasetNameFilter,
            String modeFilter,
            String contentTypeFilter,
            Boolean hasPartNumberFilter,
            double minScore,
            int limit
    ) {
        if (metadataService == null || !metadataService.isEnabled()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(1000, limit));
        double safeMinScore = Math.max(0d, Math.min(1d, minScore));
        String normalizedDatasetName = normalizeFilter(datasetNameFilter);
        String normalizedMode = normalizeMode(modeFilter);
        String normalizedContentType = normalizeContentType(contentTypeFilter);
        List<DatasetSummary> datasets = metadataService.listDatasets();
        if (datasets == null || datasets.isEmpty()) {
            return List.of();
        }
        List<AdminDatasetCatalogRow> out = new ArrayList<>();
        for (DatasetSummary summary : datasets) {
            if (summary == null) {
                continue;
            }
            String datasetName = safe(summary.datasetName());
            if (datasetName.isBlank()) {
                continue;
            }
            if (!normalizedDatasetName.isBlank()
                    && !normalizeFilter(datasetName).equals(normalizedDatasetName)) {
                continue;
            }
            List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(datasetName);
            for (DatasetVersionSummary version : versions) {
                if (version == null) {
                    continue;
                }
                DatasetFileEntry fileEntry = toDatasetFileEntry(version);
                if (fileEntry == null) {
                    continue;
                }
                readDatasetRows(
                        fileEntry,
                        normalizedMode,
                        normalizedContentType,
                        hasPartNumberFilter,
                        safeMinScore,
                        safeLimit,
                        out
                );
                if (out.size() >= safeLimit) {
                    return out;
                }
            }
        }
        return out;
    }

    private List<AdminDatasetCatalogRow> listDatasetRowsFromFilesystem(
            String datasetNameFilter,
            String modeFilter,
            String contentTypeFilter,
            Boolean hasPartNumberFilter,
            double minScore,
            int limit
    ) {
        int safeLimit = Math.max(1, Math.min(1000, limit));
        double safeMinScore = Math.max(0d, Math.min(1d, minScore));
        String normalizedDatasetName = normalizeFilter(datasetNameFilter);
        String normalizedMode = normalizeMode(modeFilter);
        String normalizedContentType = normalizeContentType(contentTypeFilter);

        List<AdminDatasetCatalogRow> out = new ArrayList<>();
        for (DatasetFileEntry fileEntry : listDatasetFileEntriesFromFilesystem()) {
            if (fileEntry.datasetPath() == null || !Files.isRegularFile(fileEntry.datasetPath())) {
                continue;
            }
            String fileDatasetName = parseDatasetName(fileEntry.datasetPathRaw());
            if (!normalizedDatasetName.isBlank()
                && !normalizeFilter(fileDatasetName).equals(normalizedDatasetName)) {
                continue;
            }
            readDatasetRows(
                    fileEntry,
                    normalizedMode,
                    normalizedContentType,
                    hasPartNumberFilter,
                    safeMinScore,
                    safeLimit,
                    out
            );
            if (out.size() >= safeLimit) {
                break;
            }
        }
        return out;
    }

    public List<AdminDatasetRegistryGroup> listDatasetRegistryGroups() {
        if (datasetsSourceMode == DatasetsSourceMode.FS_ONLY) {
            return listDatasetRegistryGroupsFromFilesystem();
        }
        CrawlMetadataService.DatasetRegistryAvailability availability = datasetRegistryAvailability();
        if (!availability.reachable()) {
            return datasetsSourceMode == DatasetsSourceMode.DB_FIRST
                    ? listDatasetRegistryGroupsFromFilesystem()
                    : List.of();
        }
        List<AdminDatasetRegistryGroup> metadataGroups = listDatasetRegistryGroupsFromMetadata();
        if (!metadataGroups.isEmpty()) {
            return metadataGroups;
        }
        if (datasetsSourceMode == DatasetsSourceMode.DB_ONLY) {
            return metadataGroups;
        }
        if (allowFallbackOnEmpty && availability.isEmpty()) {
            return listDatasetRegistryGroupsFromFilesystem();
        }
        return metadataGroups;
    }

    private List<AdminDatasetRegistryGroup> listDatasetRegistryGroupsFromMetadata() {
        if (metadataService == null || !metadataService.isEnabled()) {
            return List.of();
        }
        List<DatasetSummary> summaries = metadataService.listDatasets();
        if (summaries == null || summaries.isEmpty()) {
            return List.of();
        }
        Map<String, List<AdminDatasetRegistryVersionRow>> grouped = new LinkedHashMap<>();

        for (DatasetSummary summary : summaries) {
            if (summary == null || summary.datasetName() == null || summary.datasetName().isBlank()) {
                continue;
            }
            String datasetName = summary.datasetName();
            List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(datasetName);
            for (DatasetVersionSummary version : versions) {
                if (version == null) {
                    continue;
                }
                Path datasetPath = resolvePath(version.outputPath());
                String datasetPathRaw = firstNonBlank(
                        datasetPath == null ? "" : relativizeOrRaw(datasetPath),
                        safe(version.outputPath())
                );
                String extractionMode = firstNonBlank(
                        normalizeMode(inferModeFromPath(version.outputPath())),
                        normalizeMode(inferModeFromPath(datasetPathRaw))
                );
                AdminDatasetRegistryVersionRow row = new AdminDatasetRegistryVersionRow(
                        Math.max(0, version.datasetVersion()),
                        safe(version.runId()),
                        extractionMode,
                        Math.max(0L, version.pagesFetched()),
                        Math.max(0L, version.chunksWritten()),
                        null,
                        resolveGateStatus(version),
                        firstNonBlank(version.startedAt(), version.createdAt(), version.finishedAt()),
                        datasetPathRaw,
                        resolveSiblingArtifactPath(datasetPath, ".manifest.json"),
                        resolveReportArtifactPath(datasetPath)
                );
                grouped.computeIfAbsent(datasetName, ignored -> new ArrayList<>()).add(row);
            }
        }
        return sortRegistryGroups(grouped);
    }

    private List<AdminDatasetRegistryGroup> listDatasetRegistryGroupsFromFilesystem() {
        Map<String, List<AdminDatasetRegistryVersionRow>> grouped = new LinkedHashMap<>();

        for (DatasetFileEntry entry : listDatasetFileEntriesFromFilesystem()) {
            JsonNode manifest = readJson(resolvePath(entry.manifestPathRaw()));
            JsonNode report = readJson(resolvePath(entry.reportPathRaw()));

            String datasetName = parseDatasetName(entry.datasetPathRaw());
            int datasetVersion = entry.datasetVersion() > 0
                    ? entry.datasetVersion()
                    : intValue(path(manifest, "lineage", "outputDatasetVersion"), 0);
            String runId = firstNonBlank(
                    entry.runId(),
                    text(path(manifest, "run", "runId")),
                    text(path(manifest, "runId")),
                    extractRunIdFromDataset(entry.datasetPath())
            );
            String extractionMode = firstNonBlank(
                    entry.mode(),
                    normalizeMode(text(path(manifest, "rules", "mode"))),
                    normalizeMode(inferModeFromPath(entry.datasetPathRaw()))
            );
            long rowsIn = longValue(path(manifest, "input", "rows"), longValue(path(report, "totalLines"), 0L));
            long rowsOut = longValue(path(manifest, "output", "rows"), longValue(path(report, "keptRows"), 0L));
            Double readyRate = resolveReadyRate(report);
            String gateStatus = resolveGateStatus(manifest, report, rowsOut);
            String startedAt = firstNonBlank(
                    text(path(manifest, "run", "startedAt")),
                    text(path(report, "generatedAt")),
                    fileLastModifiedIso(entry.datasetPath())
            );

            AdminDatasetRegistryVersionRow row = new AdminDatasetRegistryVersionRow(
                    Math.max(0, datasetVersion),
                    runId,
                    extractionMode,
                    Math.max(0L, rowsIn),
                    Math.max(0L, rowsOut),
                    readyRate,
                    gateStatus,
                    startedAt,
                    entry.datasetPathRaw(),
                    safe(entry.manifestPathRaw()),
                    safe(entry.reportPathRaw())
            );
            grouped.computeIfAbsent(datasetName, ignored -> new ArrayList<>()).add(row);
        }
        return sortRegistryGroups(grouped);
    }

    private List<AdminDatasetRegistryGroup> sortRegistryGroups(Map<String, List<AdminDatasetRegistryVersionRow>> grouped) {
        
        List<AdminDatasetRegistryGroup> out = new ArrayList<>();
        for (Map.Entry<String, List<AdminDatasetRegistryVersionRow>> item : grouped.entrySet()) {
            List<AdminDatasetRegistryVersionRow> versions = new ArrayList<>(item.getValue());
            versions.sort((a, b) -> {
                int versionCmp = Integer.compare(b.datasetVersion(), a.datasetVersion());
                if (versionCmp != 0) {
                    return versionCmp;
                }
                Instant aInstant = parseInstant(a.startedAt());
                Instant bInstant = parseInstant(b.startedAt());
                if (aInstant == null && bInstant == null) {
                    return 0;
                }
                if (aInstant == null) {
                    return 1;
                }
                if (bInstant == null) {
                    return -1;
                }
                return bInstant.compareTo(aInstant);
            });
            out.add(new AdminDatasetRegistryGroup(item.getKey(), List.copyOf(versions)));
        }

        out.sort((a, b) -> {
            Instant aLatest = latestStartedAt(a.versions());
            Instant bLatest = latestStartedAt(b.versions());
            if (aLatest == null && bLatest == null) {
                return a.datasetName().compareToIgnoreCase(b.datasetName());
            }
            if (aLatest == null) {
                return 1;
            }
            if (bLatest == null) {
                return -1;
            }
            int timeCmp = bLatest.compareTo(aLatest);
            if (timeCmp != 0) {
                return timeCmp;
            }
            return a.datasetName().compareToIgnoreCase(b.datasetName());
        });

        return List.copyOf(out);
    }

    public Optional<String> readAllowedFile(String rawPath, int maxChars) {
        if (rawPath == null || rawPath.isBlank()) {
            return Optional.empty();
        }
        Path resolved = resolvePath(rawPath);
        if (resolved == null || !Files.isRegularFile(resolved)) {
            return Optional.empty();
        }
        if (!isInsideAllowedRoot(resolved)) {
            return Optional.empty();
        }
        int safeMax = Math.max(1_000, Math.min(1_000_000, maxChars));
        try (BufferedReader reader = Files.newBufferedReader(resolved, StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder();
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) >= 0) {
                if (read == 0) {
                    continue;
                }
                int remaining = safeMax - sb.length();
                if (remaining <= 0) {
                    break;
                }
                sb.append(buffer, 0, Math.min(read, remaining));
                if (sb.length() >= safeMax) {
                    break;
                }
            }
            boolean truncated = reader.read() >= 0;
            if (truncated) {
                sb.append(System.lineSeparator())
                        .append(System.lineSeparator())
                        .append("... [truncated]");
            }
            return Optional.of(sb.toString());
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    public List<RunProductCandidateSample> listRunProductCandidates(String runId, int limit) {
        String safeRunId = safe(runId).trim();
        if (safeRunId.isBlank()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(1000, limit));
        Path file = reportsRoot.resolve("product-candidates-" + safeRunId + ".json").normalize();
        JsonNode root = readJson(file);
        if (root == null || !root.isObject()) {
            return List.of();
        }
        List<RunProductCandidateSample> out = new ArrayList<>();
        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray()) {
            return List.of();
        }
        for (JsonNode node : candidates) {
            if (out.size() >= safeLimit) {
                break;
            }
            List<String> reasons = readStringArray(node.path("reasons"));
            out.add(new RunProductCandidateSample(
                    text(node.path("sourceUrl")),
                    text(node.path("candidateUrl")),
                    text(node.path("canonicalUrl")),
                    text(node.path("anchorText")),
                    doubleValue(node.path("score"), 0d),
                    reasons
            ));
        }
        return out;
    }

    public List<RunProductExtractedSample> listRunProductExtracted(String runId, int limit) {
        String safeRunId = safe(runId).trim();
        if (safeRunId.isBlank()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(1000, limit));
        Path file = reportsRoot.resolve("product-extracted-" + safeRunId + ".json").normalize();
        JsonNode root = readJson(file);
        if (root == null || !root.isObject()) {
            return List.of();
        }
        List<RunProductExtractedSample> out = new ArrayList<>();
        JsonNode samples = root.path("samples");
        if (!samples.isArray()) {
            return List.of();
        }
        for (JsonNode node : samples) {
            if (out.size() >= safeLimit) {
                break;
            }
            out.add(new RunProductExtractedSample(
                    text(node.path("id")),
                    text(node.path("url")),
                    text(node.path("title")),
                    text(node.path("brand")),
                    text(node.path("priceText")),
                    doubleValue(node.path("qualityScore"), 0d),
                    boolValue(node.path("readyMarketplaceMl"), false),
                    boolValue(node.path("highConfidenceJsonLd"), false),
                    boolValue(node.path("hasUsefulCode"), false),
                    boolValue(node.path("hasThreeDimensions"), false),
                    intValue(node.path("imageCount"), 0),
                    intValue(node.path("codesCount"), 0),
                    intValue(node.path("evidenceCount"), 0)
            ));
        }
        return out;
    }

    private List<Path> listManifestPaths() {
        if (!Files.isDirectory(datasetsRoot)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.walk(datasetsRoot, 8)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".manifest.json"))
                    .sorted(Comparator.comparingLong(this::lastModifiedMillis).reversed())
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<ManifestEntry> listManifestEntries() {
        List<ManifestEntry> out = new ArrayList<>();
        for (Path manifestPath : listManifestPaths()) {
            Optional<ManifestEntry> entry = parseManifestEntry(manifestPath);
            entry.ifPresent(out::add);
        }
        return out;
    }

    private List<Path> listDatasetJsonlPaths() {
        if (!Files.isDirectory(datasetsRoot)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.walk(datasetsRoot, 8)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jsonl"))
                    .filter(this::shouldIncludeDatasetFile)
                    .sorted(Comparator.comparingLong(this::lastModifiedMillis).reversed())
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<DatasetFileEntry> listDatasetFileEntriesFromFilesystem() {
        LinkedHashMap<String, DatasetFileEntry> byPath = new LinkedHashMap<>();
        for (ManifestEntry manifestEntry : listManifestEntries()) {
            Path datasetPath = manifestEntry.datasetPath();
            if (datasetPath == null || !Files.isRegularFile(datasetPath)) {
                continue;
            }
            String pathKey = datasetPathKey(datasetPath);
            String runId = firstNonBlank(
                    text(path(manifestEntry.manifestJson(), "run", "runId")),
                    text(path(manifestEntry.manifestJson(), "runId")),
                    extractRunIdFromDataset(datasetPath)
            );
            int datasetVersion = manifestEntry.datasetVersion() > 0
                    ? manifestEntry.datasetVersion()
                    : parseDatasetVersion(manifestEntry.datasetPathRaw());
            String mode = firstNonBlank(
                    manifestEntry.mode(),
                    normalizeMode(text(path(manifestEntry.manifestJson(), "rules", "mode"))),
                    normalizeMode(inferModeFromPath(manifestEntry.datasetPathRaw()))
            );
            byPath.put(pathKey, new DatasetFileEntry(
                    datasetPath,
                    manifestEntry.datasetPathRaw(),
                    mode,
                    datasetVersion,
                    runId,
                    manifestEntry.manifestPathRaw(),
                    manifestEntry.reportPathRaw()
            ));
        }

        for (Path datasetPath : listDatasetJsonlPaths()) {
            String pathKey = datasetPathKey(datasetPath);
            if (byPath.containsKey(pathKey)) {
                continue;
            }
            String datasetPathRaw = relativizeOrRaw(datasetPath);
            byPath.put(pathKey, new DatasetFileEntry(
                    datasetPath,
                    datasetPathRaw,
                    normalizeMode(inferModeFromPath(datasetPathRaw)),
                    parseDatasetVersion(datasetPathRaw),
                    extractRunIdFromDataset(datasetPath),
                    resolveSiblingArtifactPath(datasetPath, ".manifest.json"),
                    resolveReportArtifactPath(datasetPath)
            ));
        }

        return new ArrayList<>(byPath.values());
    }

    private boolean shouldIncludeDatasetFile(Path datasetPath) {
        if (datasetPath == null || datasetPath.getFileName() == null) {
            return false;
        }
        String name = datasetPath.getFileName().toString().toLowerCase(Locale.ROOT);
        return !name.contains(".product.ready.")
                && !name.contains(".product.all.");
    }

    private static String datasetPathKey(Path datasetPath) {
        if (datasetPath == null) {
            return "";
        }
        return datasetPath.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
    }

    private Optional<ManifestEntry> parseManifestEntry(Path manifestPath) {
        JsonNode manifest = readJson(manifestPath);
        if (manifest == null) {
            return Optional.empty();
        }
        String outputRaw = text(manifest.path("output").path("path"));
        Path datasetPath = resolvePath(outputRaw);
        String reportRaw = text(manifest.path("reports").path("datasetReport"));
        Path reportPath = resolvePath(reportRaw);
        String mode = normalizeMode(text(manifest.path("rules").path("mode")));
        int datasetVersion = intValue(manifest.path("datasetVersion"), 0);
        String manifestPathRaw = relativizeOrRaw(manifestPath);
        String reportPathRaw = reportPath == null ? "" : relativizeOrRaw(reportPath);
        String datasetPathRaw = datasetPath == null ? outputRaw : relativizeOrRaw(datasetPath);
        return Optional.of(new ManifestEntry(
                manifest,
                manifestPath,
                manifestPathRaw,
                datasetPath,
                datasetPathRaw,
                reportPath,
                reportPathRaw,
                mode,
                datasetVersion
        ));
    }

    private Optional<AdminRunViewRow> manifestToRunRow(Path manifestPath) {
        Optional<ManifestEntry> entryOpt = parseManifestEntry(manifestPath);
        if (entryOpt.isEmpty()) {
            return Optional.empty();
        }
        ManifestEntry entry = entryOpt.get();
        JsonNode manifest = entry.manifestJson();
        JsonNode report = entry.reportPath() == null ? null : readJson(entry.reportPath());

        String outputPath = firstNonBlank(entry.datasetPathRaw(), text(manifest.path("output").path("path")));
        String datasetName = parseDatasetName(outputPath);
        int datasetVersion = entry.datasetVersion() > 0
                ? entry.datasetVersion()
                : intValue(manifest.path("lineage").path("outputDatasetVersion"), intValue(path(report, "outputDatasetVersion"), 0));
        String startedAt = firstNonBlank(
                text(manifest.path("run").path("startedAt")),
                text(path(report, "generatedAt")),
                fileLastModifiedIso(manifestPath)
        );
        String endedAt = firstNonBlank(
                text(manifest.path("run").path("finishedAt")),
                text(path(report, "generatedAt"))
        );
        long rowsIn = longValue(manifest.path("input").path("rows"), longValue(path(report, "totalLines"), 0L));
        long rowsOut = longValue(manifest.path("output").path("rows"), longValue(path(report, "keptRows"), 0L));
        double productRate = doubleValue(path(report, "productRate"), Double.NaN);
        double avgScore = doubleValue(path(report, "averageQualityScoreAfterFilter"), Double.NaN);
        boolean gatePassed = boolValue(manifest.path("gate").path("passed"), boolValue(path(report, "gate", "passed"), true));
        String gateStatus = gatePassed ? "PASSED" : "FAILED";
        String status = endedAt.isBlank() ? "RUNNING" : (gatePassed ? "COMPLETED" : "FAILED");
        String runId = extractRunIdFromDataset(entry.datasetPath());
        String mode = firstNonBlank(entry.mode(), normalizeMode(inferModeFromPath(outputPath)));
        String reportPath = entry.reportPathRaw();
        String manifestPathRaw = entry.manifestPathRaw();

        return Optional.of(new AdminRunViewRow(
                runId,
                datasetName,
                Math.max(0, datasetVersion),
                mode,
                status,
                startedAt,
                endedAt,
                Math.max(0L, rowsIn),
                Math.max(0L, rowsOut),
                gateStatus,
                gateStatus,
                Double.isNaN(productRate) ? null : productRate,
                Double.isNaN(avgScore) ? null : avgScore,
                outputPath,
                manifestPathRaw,
                reportPath,
                isUuid(runId),
                true
        ));
    }

    private void readDatasetRows(
            DatasetFileEntry datasetFile,
            String modeFilter,
            String contentTypeFilter,
            Boolean hasPartNumberFilter,
            double minScore,
            int limit,
            List<AdminDatasetCatalogRow> out
    ) {
        Path file = datasetFile.datasetPath();
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }

        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (out.size() >= limit) {
                    return;
                }
                JsonNode row = parseLine(line);
                if (!(row instanceof ObjectNode objectRow)) {
                    continue;
                }
                String extractionMode = firstNonBlank(
                        normalizeMode(text(objectRow.path("extractionMode"))),
                        datasetFile.mode(),
                        normalizeMode(inferModeFromPath(datasetFile.datasetPathRaw()))
                );
                String contentType = normalizeContentType(text(objectRow.path("contentType")));
                double qualityScore = doubleValue(objectRow.path("qualityScore"), 0d);
                List<String> partNumbers = readStringArray(objectRow.path("signals").path("partNumbersDetected"));

                if (!modeFilter.isBlank() && !modeFilter.equalsIgnoreCase(extractionMode)) {
                    continue;
                }
                if (!contentTypeFilter.isBlank() && !contentTypeFilter.equalsIgnoreCase(contentType)) {
                    continue;
                }
                if (qualityScore < minScore) {
                    continue;
                }
                if (hasPartNumberFilter != null) {
                    boolean hasPartNumber = !partNumbers.isEmpty();
                    if (hasPartNumber != hasPartNumberFilter.booleanValue()) {
                        continue;
                    }
                }

                List<String> partKeywords = readStringArray(objectRow.path("signals").path("partKeywords"));
                List<String> vehicleBrands = readStringArray(objectRow.path("signals").path("vehicleBrands"));
                List<String> models = readStringArray(objectRow.path("signals").path("modelsDetected"));
                List<String> years = readStringArray(objectRow.path("signals").path("yearsDetected"));
                String runId = firstNonBlank(text(objectRow.path("runId")), datasetFile.runId(), extractRunIdFromDataset(file));
                int datasetVersion = intValue(objectRow.path("datasetVersion"), datasetFile.datasetVersion());

                out.add(new AdminDatasetCatalogRow(
                        text(objectRow.path("id")),
                        text(objectRow.path("url")),
                        runId,
                        Math.max(0, datasetVersion),
                        extractionMode,
                        contentType,
                        qualityScore,
                        partNumbers,
                        partKeywords,
                        vehicleBrands,
                        models,
                        years,
                        datasetFile.datasetPathRaw(),
                        datasetFile.manifestPathRaw(),
                        datasetFile.reportPathRaw(),
                        buildDetailJson(objectRow)
                ));
            }
        } catch (Exception ignored) {
            // Keep admin page resilient even when one file is malformed.
        }
    }

    private String buildDetailJson(ObjectNode row) {
        ObjectNode detail = mapper.createObjectNode();
        detail.put("id", text(row.path("id")));
        detail.put("url", text(row.path("url")));
        detail.put("title", text(row.path("title")));
        detail.put("contentType", normalizeContentType(text(row.path("contentType"))));
        detail.put("extractionMode", normalizeMode(text(row.path("extractionMode"))));
        detail.put("qualityScore", doubleValue(row.path("qualityScore"), 0d));
        detail.put("datasetVersion", intValue(row.path("datasetVersion"), 0));
        detail.put("runId", text(row.path("runId")));
        String chunk = text(row.path("chunk"));
        detail.put("chunkPreview", DatasetTextHeuristics.preview(chunk, 320));
        detail.set("signals", row.path("signals"));
        if (row.has("entities")) {
            detail.set("entities", row.path("entities"));
        }
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(detail);
        } catch (Exception e) {
            return detail.toString();
        }
    }

    private JsonNode parseLine(String line) {
        if (line == null || line.isBlank()) {
            return null;
        }
        try {
            return mapper.readTree(line);
        } catch (Exception e) {
            return null;
        }
    }

    private JsonNode readJson(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return null;
        }
        try {
            return mapper.readTree(path.toFile());
        } catch (Exception e) {
            return null;
        }
    }

    private Path resolvePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        try {
            String normalizedRaw = rawPath.trim().replace('\\', '/');
            Path candidate = Path.of(normalizedRaw);
            if (!candidate.isAbsolute()) {
                candidate = projectRoot.resolve(candidate);
            }
            return candidate.normalize();
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isInsideAllowedRoot(Path path) {
        if (path == null) {
            return false;
        }
        Path normalized = path.toAbsolutePath().normalize();
        return normalized.startsWith(datasetsRoot) || normalized.startsWith(reportsRoot);
    }

    private String relativizeOrRaw(Path path) {
        if (path == null) {
            return "";
        }
        try {
            Path normalized = path.toAbsolutePath().normalize();
            if (normalized.startsWith(projectRoot)) {
                return projectRoot.relativize(normalized).toString();
            }
            return normalized.toString();
        } catch (Exception e) {
            return path.toString();
        }
    }

    private String parseDatasetName(String outputPath) {
        String normalizedPath = outputPath == null ? "" : outputPath.replace('\\', '/');
        String fileName = normalizedPath.isBlank() ? "" : Path.of(normalizedPath).getFileName().toString();
        Matcher matcher = DATASET_FILE_PATTERN.matcher(fileName);
        if (matcher.matches()) {
            return matcher.group(1);
        }
        return fileName.isBlank() ? "dataset" : fileName.replace(".jsonl", "");
    }

    private int parseDatasetVersion(String outputPath) {
        String normalizedPath = outputPath == null ? "" : outputPath.replace('\\', '/');
        String fileName = normalizedPath.isBlank() ? "" : Path.of(normalizedPath).getFileName().toString();
        Matcher matcher = DATASET_VERSION_PATTERN.matcher(fileName);
        if (!matcher.matches()) {
            return 0;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean matchesRunFilters(AdminRunViewRow row, String datasetFilter, String statusFilter) {
        if (row == null) {
            return false;
        }
        String datasetNeedle = normalizeFilter(datasetFilter);
        if (!datasetNeedle.isBlank()) {
            String haystack = (
                    safe(row.datasetName()) + " " +
                            safe(row.outputPath()) + " " +
                            safe(row.manifestPath())
            ).toLowerCase(Locale.ROOT);
            if (!haystack.contains(datasetNeedle)) {
                return false;
            }
        }

        String statusNeedle = normalizeFilter(statusFilter);
        if (!statusNeedle.isBlank()) {
            String status = (
                    safe(row.status()) + " " +
                            safe(row.gateStatus())
            ).toLowerCase(Locale.ROOT);
            if (!status.contains(statusNeedle)) {
                return false;
            }
        }
        return true;
    }

    private String extractRunIdFromDataset(Path datasetPath) {
        if (datasetPath == null || !Files.isRegularFile(datasetPath)) {
            return "";
        }
        try (BufferedReader reader = Files.newBufferedReader(datasetPath, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode row = parseLine(line);
                if (row == null) {
                    continue;
                }
                String runId = text(row.path("runId"));
                if (!runId.isBlank()) {
                    return runId;
                }
            }
        } catch (Exception ignored) {
            return "";
        }
        return "";
    }

    private static String inferModeFromPath(String path) {
        String value = safe(path).toLowerCase(Locale.ROOT);
        if (value.contains(".compatible")) {
            return "COMPATIBLE";
        }
        if (value.contains(".discover")) {
            return "DISCOVER";
        }
        if (value.contains(".product.")) {
            return "DISCOVER";
        }
        return "";
    }

    private DatasetFileEntry toDatasetFileEntry(DatasetVersionSummary version) {
        if (version == null) {
            return null;
        }
        String outputPath = safe(version.outputPath());
        Path datasetPath = resolvePath(outputPath);
        if (datasetPath == null || !Files.isRegularFile(datasetPath)) {
            return null;
        }
        String datasetPathRaw = relativizeOrRaw(datasetPath);
        String mode = firstNonBlank(
                normalizeMode(inferModeFromPath(outputPath)),
                normalizeMode(inferModeFromPath(datasetPathRaw))
        );
        return new DatasetFileEntry(
                datasetPath,
                datasetPathRaw,
                mode,
                Math.max(0, version.datasetVersion()),
                safe(version.runId()),
                resolveSiblingArtifactPath(datasetPath, ".manifest.json"),
                resolveReportArtifactPath(datasetPath)
        );
    }

    private String resolveSiblingArtifactPath(Path datasetPath, String artifactSuffix) {
        if (datasetPath == null || artifactSuffix == null || artifactSuffix.isBlank()) {
            return "";
        }
        String fileName = datasetPath.getFileName() == null ? "" : datasetPath.getFileName().toString();
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".jsonl")) {
            return "";
        }
        String stem = fileName.substring(0, fileName.length() - ".jsonl".length());
        Path candidate = datasetPath.resolveSibling(stem + artifactSuffix).normalize();
        if (Files.isRegularFile(candidate)) {
            return relativizeOrRaw(candidate);
        }
        return "";
    }

    private String resolveReportArtifactPath(Path datasetPath) {
        if (datasetPath == null) {
            return "";
        }
        String fileName = datasetPath.getFileName() == null ? "" : datasetPath.getFileName().toString();
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".jsonl")) {
            return "";
        }
        String stem = fileName.substring(0, fileName.length() - ".jsonl".length());
        Path sibling = datasetPath.resolveSibling(stem + ".report.json").normalize();
        if (Files.isRegularFile(sibling)) {
            return relativizeOrRaw(sibling);
        }
        Path reportsCandidate = reportsRoot.resolve(stem + ".report.json").normalize();
        if (Files.isRegularFile(reportsCandidate)) {
            return relativizeOrRaw(reportsCandidate);
        }
        return "";
    }

    private static String resolveGateStatus(DatasetVersionSummary version) {
        if (version == null) {
            return "";
        }
        String publishStatus = safe(version.publishStatus()).toUpperCase(Locale.ROOT);
        if (publishStatus.contains("BLOCK")
                || publishStatus.contains("REJECT")
                || publishStatus.contains("FAIL")) {
            return "FAILED";
        }
        String status = normalizeStatus(version.status());
        if (status.contains("FAIL")
                || status.contains("ERROR")
                || status.contains("CANCEL")
                || status.contains("INCOMPLETE")
                || status.contains("MISSING")) {
            return "FAILED";
        }
        if ("COMPLETED".equals(status)) {
            return "PASSED";
        }
        return "";
    }

    private static Double resolveReadyRate(JsonNode report) {
        double value = doubleValue(path(report, "readyRate"), Double.NaN);
        if (Double.isFinite(value)) {
            return value;
        }
        value = doubleValue(path(report, "productReadyRate"), Double.NaN);
        if (Double.isFinite(value)) {
            return value;
        }
        value = doubleValue(path(report, "gate", "productReadyRate"), Double.NaN);
        if (Double.isFinite(value)) {
            return value;
        }
        long rowsReady = longValue(path(report, "rowsReady"), -1L);
        long rowsAll = longValue(path(report, "rowsAll"), -1L);
        if (rowsAll > 0L && rowsReady >= 0L) {
            return rowsReady / (double) rowsAll;
        }
        return null;
    }

    private static String resolveGateStatus(JsonNode manifest, JsonNode report) {
        return resolveGateStatus(manifest, report, 0L);
    }

    private static String resolveGateStatus(JsonNode manifest, JsonNode report, long rowsOut) {
        JsonNode safeManifest = manifest == null ? null : manifest;
        if (boolValue(path(safeManifest, "gate", "passed"), false)) {
            return "PASSED";
        }
        if (path(safeManifest, "gate", "passed") != null && !path(safeManifest, "gate", "passed").isMissingNode()) {
            return "FAILED";
        }
        if (boolValue(path(report, "gate", "passed"), false)) {
            return "PASSED";
        }
        if (path(report, "gate", "passed") != null && !path(report, "gate", "passed").isMissingNode()) {
            return "FAILED";
        }
        if (rowsOut > 0L) {
            return "PASSED";
        }
        return "";
    }

    private static Instant latestStartedAt(List<AdminDatasetRegistryVersionRow> versions) {
        if (versions == null || versions.isEmpty()) {
            return null;
        }
        Instant max = null;
        for (AdminDatasetRegistryVersionRow version : versions) {
            if (version == null) {
                continue;
            }
            Instant instant = parseInstant(version.startedAt());
            if (instant == null) {
                continue;
            }
            if (max == null || instant.isAfter(max)) {
                max = instant;
            }
        }
        return max;
    }

    private static String normalizeMode(String mode) {
        String normalized = safe(mode).trim().toUpperCase(Locale.ROOT);
        if ("DISCOVER".equals(normalized) || "COMPATIBLE".equals(normalized)) {
            return normalized;
        }
        return "";
    }

    private static String normalizeContentType(String contentType) {
        String normalized = safe(contentType).trim().toUpperCase(Locale.ROOT);
        if (ALLOWED_CONTENT_TYPES.contains(normalized)) {
            return normalized;
        }
        return "";
    }

    private static String normalizeStatus(String status) {
        String normalized = safe(status).trim().toUpperCase(Locale.ROOT);
        return normalized.isBlank() ? "UNKNOWN" : normalized;
    }

    private static String normalizeFilter(String value) {
        return safe(value).trim().toLowerCase(Locale.ROOT);
    }

    private static String runKey(String runId, String outputPath, int version) {
        String normalizedRunId = runId == null ? "" : runId.trim();
        String normalizedOutput = outputPath == null ? "" : outputPath.trim().toLowerCase(Locale.ROOT);
        if (!normalizedRunId.isBlank() && !normalizedOutput.isBlank()) {
            return "run:" + normalizedRunId + "|out:" + normalizedOutput;
        }
        if (!normalizedRunId.isBlank()) {
            return "run:" + normalizedRunId;
        }
        if (!normalizedOutput.isBlank()) {
            return "out:" + normalizedOutput;
        }
        return "version:" + Math.max(0, version);
    }

    private static Instant sortInstantForRun(AdminRunViewRow row) {
        Instant started = parseInstant(row == null ? "" : row.startedAt());
        if (started != null) {
            return started;
        }
        Instant ended = parseInstant(row == null ? "" : row.endedAt());
        if (ended != null) {
            return ended;
        }
        return Instant.EPOCH;
    }

    private static List<String> readStringArray(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (JsonNode item : node) {
            if (item == null || item.isNull()) {
                continue;
            }
            String value = item.asText("");
            if (value == null || value.isBlank()) {
                continue;
            }
            out.add(value.trim());
        }
        return List.copyOf(out);
    }

    private static JsonNode path(JsonNode node, String... names) {
        JsonNode current = node;
        if (current == null) {
            return null;
        }
        for (String name : names) {
            if (current == null) {
                return null;
            }
            current = current.path(name);
        }
        return current;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return "";
        }
        return node.asText("");
    }

    private static int intValue(JsonNode node, int fallback) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        return node.asInt(fallback);
    }

    private static long longValue(JsonNode node, long fallback) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        return node.asLong(fallback);
    }

    private static double doubleValue(JsonNode node, double fallback) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        return node.asDouble(fallback);
    }

    private static boolean boolValue(JsonNode node, boolean fallback) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        return node.asBoolean(fallback);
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

    private String fileLastModifiedIso(Path path) {
        try {
            FileTime value = Files.getLastModifiedTime(path);
            return value.toInstant().toString();
        } catch (Exception e) {
            return "";
        }
    }

    private long lastModifiedMillis(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (Exception e) {
            return Long.MIN_VALUE;
        }
    }

    private static boolean isUuid(String value) {
        return UUID_PATTERN.matcher(safe(value)).matches();
    }

    private static Instant parseInstant(String iso) {
        if (iso == null || iso.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(iso.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record ManifestEntry(
            JsonNode manifestJson,
            Path manifestPath,
            String manifestPathRaw,
            Path datasetPath,
            String datasetPathRaw,
            Path reportPath,
            String reportPathRaw,
            String mode,
            int datasetVersion
    ) {
    }

    private record DatasetFileEntry(
            Path datasetPath,
            String datasetPathRaw,
            String mode,
            int datasetVersion,
            String runId,
            String manifestPathRaw,
            String reportPathRaw
    ) {
    }

    private enum DatasetsSourceMode {
        DB_FIRST("db_first"),
        DB_ONLY("db_only"),
        FS_ONLY("fs_only");

        private final String value;

        DatasetsSourceMode(String value) {
            this.value = value;
        }

        private static DatasetsSourceMode fromRaw(String raw) {
            String normalized = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            return switch (normalized) {
                case "db_only" -> DB_ONLY;
                case "fs_only" -> FS_ONLY;
                default -> DB_FIRST;
            };
        }
    }
}
