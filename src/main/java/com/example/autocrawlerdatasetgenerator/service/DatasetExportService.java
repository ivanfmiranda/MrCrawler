package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.DatasetChunkExportRow;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportStatus;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import tools.dataset.signals.DimensionsNormalizer;
import tools.dataset.signals.PartCodesNormalizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.apache.parquet.avro.AvroParquetWriter;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.metadata.CompressionCodecName;
import org.apache.parquet.io.OutputFile;
import org.apache.parquet.io.PositionOutputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

@Service
public class DatasetExportService {
    private static final Schema PARQUET_SCHEMA = new Schema.Parser().parse("""
            {
              "type":"record",
              "name":"dataset_chunk_export",
              "fields":[
                {"name":"datasetName","type":"string"},
                {"name":"datasetVersion","type":"int"},
                {"name":"runId","type":"string"},
                {"name":"chunkId","type":"string"},
                {"name":"url","type":"string"},
                {"name":"title","type":["null","string"],"default":null},
                {"name":"chunkText","type":"string"},
                {"name":"termsJson","type":["null","string"],"default":null},
                {"name":"codesJson","type":["null","string"],"default":null},
                {"name":"dimensionsJson","type":["null","string"],"default":null},
                {"name":"chunkSha","type":"string"},
                {"name":"createdAt","type":["null","string"],"default":null}
              ]
            }
            """);

    private final CrawlMetadataService metadataService;
    private final CrawlerMetrics metrics;
    private final ObjectMapper mapper = new ObjectMapper();
    private final PartCodesNormalizer partCodesNormalizer = new PartCodesNormalizer();
    private final DimensionsNormalizer dimensionsNormalizer = new DimensionsNormalizer();
    private final ThreadPoolExecutor executor;
    private final Path localExportBaseDir;
    private final long presignTtlSeconds;
    private final String signingSecret;
    private final boolean s3Enabled;
    private final String s3Bucket;
    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final Map<String, ExportJobState> jobsById = new ConcurrentHashMap<>();
    private final Map<String, String> latestJobByKey = new ConcurrentHashMap<>();

    @Autowired
    public DatasetExportService(
            CrawlMetadataService metadataService,
            CrawlerMetrics metrics,
            @Value("${crawler.export.workers:2}") int workers,
            @Value("${crawler.export.dir:exports}") String localExportDir,
            @Value("${crawler.export.presign-ttl-seconds:3600}") long presignTtlSeconds,
            @Value("${crawler.export.signing-secret:change-me-export-secret}") String signingSecret,
            @Value("${crawler.export.s3.enabled:false}") boolean s3Enabled,
            @Value("${crawler.export.s3.endpoint:}") String s3Endpoint,
            @Value("${crawler.export.s3.region:us-east-1}") String s3Region,
            @Value("${crawler.export.s3.bucket:}") String s3Bucket,
            @Value("${crawler.export.s3.access-key:}") String s3AccessKey,
            @Value("${crawler.export.s3.secret-key:}") String s3SecretKey,
            @Value("${crawler.export.s3.path-style:true}") boolean s3PathStyle
    ) {
        this.metadataService = metadataService;
        this.metrics = metrics;
        this.executor = (ThreadPoolExecutor) Executors.newFixedThreadPool(Math.max(1, workers));
        this.localExportBaseDir = Path.of(localExportDir);
        this.presignTtlSeconds = Math.max(60L, presignTtlSeconds);
        this.signingSecret = signingSecret == null || signingSecret.isBlank()
                ? "change-me-export-secret"
                : signingSecret.trim();
        this.s3Enabled = s3Enabled;
        this.s3Bucket = s3Bucket == null ? "" : s3Bucket.trim();
        try {
            Files.createDirectories(this.localExportBaseDir);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create export directory: " + this.localExportBaseDir, e);
        }

        if (s3Enabled) {
            if (this.s3Bucket.isBlank()) {
                throw new IllegalStateException("crawler.export.s3.bucket is required when S3 export is enabled.");
            }
            StaticCredentialsProvider creds = StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(
                            s3AccessKey == null ? "" : s3AccessKey,
                            s3SecretKey == null ? "" : s3SecretKey
                    )
            );
            Region region = Region.of((s3Region == null || s3Region.isBlank()) ? "us-east-1" : s3Region.trim());
            S3Configuration s3Config = S3Configuration.builder()
                    .pathStyleAccessEnabled(s3PathStyle)
                    .build();

            S3ClientBuilder s3Builder = S3Client.builder()
                    .credentialsProvider(creds)
                    .region(region)
                    .serviceConfiguration(s3Config);
            S3Presigner.Builder presignerBuilder = S3Presigner.builder()
                    .credentialsProvider(creds)
                    .region(region)
                    .serviceConfiguration(s3Config);

            if (s3Endpoint != null && !s3Endpoint.isBlank()) {
                URI endpoint = URI.create(s3Endpoint.trim());
                s3Builder = s3Builder.endpointOverride(endpoint);
                presignerBuilder = presignerBuilder.endpointOverride(endpoint);
            }
            this.s3Client = s3Builder.build();
            this.s3Presigner = presignerBuilder.build();
        } else {
            this.s3Client = null;
            this.s3Presigner = null;
        }
    }

    public DatasetExportService(
            CrawlMetadataService metadataService,
            int workers,
            String localExportDir,
            long presignTtlSeconds,
            String signingSecret,
            boolean s3Enabled,
            String s3Endpoint,
            String s3Region,
            String s3Bucket,
            String s3AccessKey,
            String s3SecretKey,
            boolean s3PathStyle
    ) {
        this(
                metadataService,
                null,
                workers,
                localExportDir,
                presignTtlSeconds,
                signingSecret,
                s3Enabled,
                s3Endpoint,
                s3Region,
                s3Bucket,
                s3AccessKey,
                s3SecretKey,
                s3PathStyle
        );
    }

    public DatasetExportJobResult requestExport(String datasetName, int datasetVersion, DatasetExportFormat format, boolean force) {
        if (!metadataService.isEnabled()) {
            throw new IllegalStateException("Metadata is disabled. Enable metadata to use exports.");
        }
        incrementMetric("crawler.export.request.total");

        String normalizedDataset = sanitizeDatasetName(datasetName);
        if (normalizedDataset.isBlank() || datasetVersion <= 0) {
            incrementMetric("crawler.export.request.invalid.total");
            throw new IllegalArgumentException("Invalid dataset/version for export.");
        }
        if (!metadataService.datasetVersionExists(normalizedDataset, datasetVersion)) {
            incrementMetric("crawler.export.request.invalid.total");
            throw new IllegalArgumentException("Dataset version not found: " + normalizedDataset + " v" + datasetVersion);
        }

        String key = normalizedDataset + "|" + datasetVersion + "|" + format.wire();
        if (!force) {
            String jobId = latestJobByKey.get(key);
            if (jobId != null) {
                ExportJobState existing = jobsById.get(jobId);
                if (existing != null && existing.status != DatasetExportStatus.FAILED) {
                    incrementMetric("crawler.export.request.reused.total");
                    return toResult(existing);
                }
            }
        }

        ExportJobState state = new ExportJobState();
        state.exportId = UUID.randomUUID().toString();
        state.datasetName = normalizedDataset;
        state.datasetVersion = datasetVersion;
        state.format = format;
        state.status = DatasetExportStatus.PENDING;
        state.createdAt = Instant.now();

        jobsById.put(state.exportId, state);
        latestJobByKey.put(key, state.exportId);
        executor.submit(() -> runExportJob(state.exportId));
        updateExportWorkerMetrics();
        return toResult(state);
    }

    public Optional<DatasetExportJobResult> getExportJob(String exportId) {
        ExportJobState state = jobsById.get(exportId);
        return state == null ? Optional.empty() : Optional.of(toResult(state));
    }

    public List<DatasetExportJobResult> listExportJobs(int limit) {
        int bounded = Math.max(1, limit);
        List<DatasetExportJobResult> out = new java.util.ArrayList<>();
        for (ExportJobState state : jobsById.values()) {
            out.add(toResult(state));
        }
        out.sort((a, b) -> {
            Instant left = parseInstantSafe(a.createdAt());
            Instant right = parseInstantSafe(b.createdAt());
            return right.compareTo(left);
        });
        if (out.size() <= bounded) {
            return out;
        }
        return out.subList(0, bounded);
    }

    public Optional<LocalExportFile> openLocalFile(String exportId, String type, long expiresEpochSeconds, String signature) {
        ExportJobState state = jobsById.get(exportId);
        if (state == null || state.status != DatasetExportStatus.COMPLETED) {
            return Optional.empty();
        }
        if (s3Enabled) {
            return Optional.empty();
        }
        if (!isSignatureValid(exportId, type, expiresEpochSeconds, signature)) {
            return Optional.empty();
        }

        Path file;
        String contentType;
        String fileName;
        if ("manifest".equalsIgnoreCase(type)) {
            if (state.localManifestPath == null || !Files.exists(state.localManifestPath)) {
                return Optional.empty();
            }
            file = state.localManifestPath;
            contentType = "application/json";
            fileName = "dataset-card.json";
        } else {
            if (state.localFilePath == null || !Files.exists(state.localFilePath)) {
                return Optional.empty();
            }
            file = state.localFilePath;
            contentType = state.format.contentType();
            fileName = state.datasetName + "-v" + state.datasetVersion + state.format.extension();
        }
        Resource resource = new FileSystemResource(file);
        return Optional.of(new LocalExportFile(resource, contentType, fileName));
    }

    private void runExportJob(String exportId) {
        ExportJobState state = jobsById.get(exportId);
        if (state == null) {
            return;
        }
        long startedNanos = System.nanoTime();
        Path tempDir = null;
        synchronized (state.lock) {
            state.status = DatasetExportStatus.RUNNING;
            state.startedAt = Instant.now();
        }
        incrementMetric("crawler.export.running.total");
        updateExportWorkerMetrics();

        try {
            List<DatasetChunkExportRow> rows = metadataService.listDatasetChunkRows(state.datasetName, state.datasetVersion);
            if (rows.isEmpty()) {
                throw new IllegalStateException("No chunk rows found for export.");
            }

            tempDir = Files.createTempDirectory("dataset-export-" + exportId);
            Path exportFile = tempDir.resolve("dataset-" + state.datasetName + "-v" + state.datasetVersion + state.format.extension());
            writeExportFile(exportFile, state.format, rows);

            String checksum = sha256OfFile(exportFile);
            long size = Files.size(exportFile);

            Path manifestFile = tempDir.resolve("dataset-card.json");
            writeManifest(manifestFile, state, rows.size(), size, checksum);

            Instant expiresAt = Instant.now().plusSeconds(presignTtlSeconds);
            if (s3Enabled) {
                String prefix = "datasets/" + state.datasetName + "/v" + String.format("%04d", state.datasetVersion)
                        + "/exports/" + state.exportId + "/";
                String exportKey = prefix + "dataset" + state.format.extension();
                String manifestKey = prefix + "dataset-card.json";
                uploadToS3(exportFile, exportKey, state.format.contentType());
                uploadToS3(manifestFile, manifestKey, "application/json");

                synchronized (state.lock) {
                    state.downloadUrl = presignS3(exportKey, presignTtlSeconds);
                    state.manifestUrl = presignS3(manifestKey, presignTtlSeconds);
                    state.storageKey = exportKey;
                    state.storageManifestKey = manifestKey;
                    state.expiresAt = expiresAt;
                }
            } else {
                Path base = localExportBaseDir
                        .resolve(state.datasetName)
                        .resolve("v" + String.format("%04d", state.datasetVersion))
                        .resolve("exports")
                        .resolve(state.exportId);
                Files.createDirectories(base);
                Path localFile = base.resolve("dataset" + state.format.extension());
                Path localManifest = base.resolve("dataset-card.json");
                Files.copy(exportFile, localFile, StandardCopyOption.REPLACE_EXISTING);
                Files.copy(manifestFile, localManifest, StandardCopyOption.REPLACE_EXISTING);

                String downloadSig = sign(state.exportId, "download", expiresAt.getEpochSecond());
                String manifestSig = sign(state.exportId, "manifest", expiresAt.getEpochSecond());
                synchronized (state.lock) {
                    state.localFilePath = localFile;
                    state.localManifestPath = localManifest;
                    state.downloadUrl = "/exports/" + state.exportId + "/download?expires=" + expiresAt.getEpochSecond() + "&sig=" + downloadSig;
                    state.manifestUrl = "/exports/" + state.exportId + "/manifest?expires=" + expiresAt.getEpochSecond() + "&sig=" + manifestSig;
                    state.expiresAt = expiresAt;
                }
            }

            synchronized (state.lock) {
                state.checksumSha256 = checksum;
                state.fileSizeBytes = size;
                state.status = DatasetExportStatus.COMPLETED;
                state.finishedAt = Instant.now();
            }
            incrementMetric("crawler.export.completed.total");
        } catch (Exception e) {
            synchronized (state.lock) {
                state.status = DatasetExportStatus.FAILED;
                state.finishedAt = Instant.now();
                state.error = e.getMessage();
            }
            incrementMetric("crawler.export.failed.total");
        } finally {
            long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
            if (metrics != null) {
                metrics.recordExportLatency(elapsedMs);
            }
            updateExportWorkerMetrics();
            deleteRecursively(tempDir);
        }
    }

    private void writeExportFile(Path output, DatasetExportFormat format, List<DatasetChunkExportRow> rows) throws Exception {
        if (format == DatasetExportFormat.PARQUET) {
            writeParquet(output, rows);
            return;
        }
        try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            for (DatasetChunkExportRow row : rows) {
                ExportSignalEnrichment enrichment = extractSignalEnrichment(row);
                Map<String, Object> line = exportMap(row, enrichment);
                writer.write(mapper.writeValueAsString(line));
                writer.newLine();
            }
        }
    }

    private void writeParquet(Path output, List<DatasetChunkExportRow> rows) throws Exception {
        try (ParquetWriter<GenericRecord> writer = AvroParquetWriter.<GenericRecord>builder(new LocalParquetOutputFile(output))
                .withSchema(PARQUET_SCHEMA)
                .withCompressionCodec(CompressionCodecName.SNAPPY)
                .build()) {
            for (DatasetChunkExportRow row : rows) {
                ExportSignalEnrichment enrichment = extractSignalEnrichment(row);
                GenericRecord record = new GenericData.Record(PARQUET_SCHEMA);
                record.put("datasetName", row.datasetName());
                record.put("datasetVersion", row.datasetVersion());
                record.put("runId", row.runId() == null ? "" : row.runId());
                record.put("chunkId", row.chunkId() == null ? "" : row.chunkId());
                record.put("url", row.url() == null ? "" : row.url());
                record.put("title", row.title());
                record.put("chunkText", row.chunkText() == null ? "" : row.chunkText());
                record.put("termsJson", row.termsJson());
                record.put("codesJson", enrichment.codesJson());
                record.put("dimensionsJson", enrichment.dimensionsJson());
                record.put("chunkSha", row.chunkSha() == null ? "" : row.chunkSha());
                record.put("createdAt", row.createdAt());
                writer.write(record);
            }
        }
    }

    private void writeManifest(Path output, ExportJobState state, int rowsCount, long bytes, String checksum) throws Exception {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("schemaVersion", 1);
        card.put("exportId", state.exportId);
        card.put("datasetName", state.datasetName);
        card.put("datasetVersion", state.datasetVersion);
        card.put("format", state.format.wire());
        card.put("rows", rowsCount);
        card.put("bytes", bytes);
        card.put("checksumSha256", checksum);
        card.put("generatedAt", Instant.now().toString());

        Optional<DatasetSummary> datasetOpt = metadataService.listDatasets().stream()
                .filter(ds -> ds.datasetName().equals(state.datasetName))
                .findFirst();
        datasetOpt.ifPresent(ds -> {
            Map<String, Object> dataset = new LinkedHashMap<>();
            dataset.put("description", ds.description());
            dataset.put("domain", ds.domain());
            dataset.put("owner", ds.owner());
            dataset.put("crawlFrequency", ds.crawlFrequency());
            dataset.put("visibility", ds.visibility());
            dataset.put("license", ds.license());
            dataset.put("termsOfUseUrl", ds.termsOfUseUrl());
            dataset.put("sourceAttribution", ds.sourceAttribution());
            card.put("dataset", dataset);
        });

        Optional<DatasetVersionSummary> versionOpt = metadataService.listDatasetVersions(state.datasetName).stream()
                .filter(v -> v.datasetVersion() == state.datasetVersion)
                .findFirst();
        versionOpt.ifPresent(v -> {
            Map<String, Object> version = new LinkedHashMap<>();
            version.put("runId", v.runId());
            version.put("status", v.status());
            version.put("publishStatus", v.publishStatus());
            version.put("publishReason", v.publishReason());
            version.put("publishedAt", v.publishedAt());
            version.put("qualityScore", v.qualityScore());
            version.put("source", v.source());
            version.put("sourceRef", v.sourceRef());
            card.put("version", version);
        });

        try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            writer.write(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(card));
        }
    }

    private void uploadToS3(Path file, String key, String contentType) {
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(s3Bucket)
                .key(key)
                .contentType(contentType)
                .build();
        s3Client.putObject(request, file);
    }

    private String presignS3(String key, long ttlSeconds) {
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(s3Bucket)
                .key(key)
                .build();
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofSeconds(ttlSeconds))
                .getObjectRequest(getObjectRequest)
                .build();
        return s3Presigner.presignGetObject(presignRequest).url().toString();
    }

    private boolean isSignatureValid(String exportId, String type, long expiresEpochSeconds, String signature) {
        if (exportId == null || exportId.isBlank() || signature == null || signature.isBlank()) {
            return false;
        }
        if (expiresEpochSeconds <= 0L) {
            return false;
        }
        if (Instant.now().getEpochSecond() > expiresEpochSeconds) {
            return false;
        }
        String expected = sign(exportId, type, expiresEpochSeconds);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String exportId, String type, long expiresEpochSeconds) {
        String payload = exportId + ":" + type + ":" + expiresEpochSeconds;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String sha256OfFile(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) {
                    md.update(buffer, 0, read);
                }
            }
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var stream = Files.walk(root)) {
            stream.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (Exception ignored) {
                        }
                    });
        } catch (Exception ignored) {
        }
    }

    private static final class LocalParquetOutputFile implements OutputFile {
        private final Path output;

        private LocalParquetOutputFile(Path output) {
            this.output = output;
        }

        @Override
        public PositionOutputStream create(long blockSizeHint) throws java.io.IOException {
            Path parent = output.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            OutputStream stream = Files.newOutputStream(
                    output,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            );
            return new CountingPositionOutputStream(stream);
        }

        @Override
        public PositionOutputStream createOrOverwrite(long blockSizeHint) throws java.io.IOException {
            return create(blockSizeHint);
        }

        @Override
        public boolean supportsBlockSize() {
            return false;
        }

        @Override
        public long defaultBlockSize() {
            return 0L;
        }
    }

    private static final class CountingPositionOutputStream extends PositionOutputStream {
        private final OutputStream delegate;
        private long position;

        private CountingPositionOutputStream(OutputStream delegate) {
            this.delegate = delegate;
            this.position = 0L;
        }

        @Override
        public long getPos() {
            return position;
        }

        @Override
        public void write(int b) throws java.io.IOException {
            delegate.write(b);
            position += 1L;
        }

        @Override
        public void write(byte[] b, int off, int len) throws java.io.IOException {
            delegate.write(b, off, len);
            position += len;
        }

        @Override
        public void flush() throws java.io.IOException {
            delegate.flush();
        }

        @Override
        public void close() throws java.io.IOException {
            delegate.close();
        }
    }

    private ExportSignalEnrichment extractSignalEnrichment(DatasetChunkExportRow row) {
        String merged = ((row == null ? "" : row.title()) + " " + (row == null ? "" : row.chunkText())).trim();
        List<PartCodesNormalizer.PartCode> codes = partCodesNormalizer.normalize(merged);
        DimensionsNormalizer.Dimensions dimensions = dimensionsNormalizer.normalize(merged);
        try {
            return new ExportSignalEnrichment(
                    codes,
                    dimensions,
                    codes.isEmpty() ? null : mapper.writeValueAsString(codes),
                    (dimensions == null || !dimensions.hasAnyValue()) ? null : mapper.writeValueAsString(dimensions)
            );
        } catch (Exception ignored) {
            return new ExportSignalEnrichment(codes, dimensions, null, null);
        }
    }

    private static Map<String, Object> exportMap(DatasetChunkExportRow row, ExportSignalEnrichment enrichment) {
        Map<String, Object> map = new HashMap<>();
        map.put("datasetName", row.datasetName());
        map.put("datasetVersion", row.datasetVersion());
        map.put("runId", row.runId());
        map.put("chunkId", row.chunkId());
        map.put("url", row.url());
        map.put("title", row.title());
        map.put("chunk", row.chunkText());
        map.put("termsJson", row.termsJson());
        map.put("chunkSha", row.chunkSha());
        map.put("createdAt", row.createdAt());
        map.put("codes", enrichment == null ? List.of() : enrichment.codes());
        if (enrichment != null && enrichment.dimensions() != null && enrichment.dimensions().hasAnyValue()) {
            map.put("dimensions", enrichment.dimensions());
        }
        return map;
    }

    private static String sanitizeDatasetName(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\-_]+", "-");
        normalized = normalized.replaceAll("-{2,}", "-").replaceAll("^-+", "").replaceAll("-+$", "");
        return normalized;
    }

    private static String toIso(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    public ExportWorkerHealth workerHealth() {
        long pending = jobsById.values().stream()
                .filter(state -> state.status == DatasetExportStatus.PENDING || state.status == DatasetExportStatus.RUNNING)
                .count();
        long failed = jobsById.values().stream()
                .filter(state -> state.status == DatasetExportStatus.FAILED)
                .count();
        long completed = jobsById.values().stream()
                .filter(state -> state.status == DatasetExportStatus.COMPLETED)
                .count();
        return new ExportWorkerHealth(
                !executor.isShutdown() && !executor.isTerminated(),
                executor.getPoolSize(),
                executor.getActiveCount(),
                executor.getQueue().size(),
                pending,
                failed,
                completed
        );
    }

    private static Instant parseInstantSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return Instant.EPOCH;
        }
        try {
            return Instant.parse(raw);
        } catch (Exception ignored) {
            return Instant.EPOCH;
        }
    }

    private static Long toLong(long value) {
        return value < 0 ? null : value;
    }

    private DatasetExportJobResult toResult(ExportJobState state) {
        synchronized (state.lock) {
            return new DatasetExportJobResult(
                    state.exportId,
                    state.datasetName,
                    state.datasetVersion,
                    state.format.wire(),
                    state.status.name(),
                    toIso(state.createdAt),
                    toIso(state.startedAt),
                    toIso(state.finishedAt),
                    state.checksumSha256,
                    state.fileSizeBytes == null ? null : toLong(state.fileSizeBytes),
                    state.downloadUrl,
                    state.manifestUrl,
                    state.error
            );
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
        if (s3Presigner != null) {
            s3Presigner.close();
        }
        if (s3Client != null) {
            s3Client.close();
        }
    }

    private void incrementMetric(String metricName) {
        if (metrics != null) {
            metrics.incrementCounter(metricName);
        }
    }

    private void updateExportWorkerMetrics() {
        if (metrics == null) {
            return;
        }
        metrics.incrementCounter("crawler.export.worker.heartbeat.total");
    }

    public record LocalExportFile(Resource resource, String contentType, String fileName) {
    }

    public record ExportWorkerHealth(
            boolean running,
            int poolSize,
            int activeThreads,
            int queueSize,
            long pendingJobs,
            long failedJobs,
            long completedJobs
    ) {
    }

    private record ExportSignalEnrichment(
            List<PartCodesNormalizer.PartCode> codes,
            DimensionsNormalizer.Dimensions dimensions,
            String codesJson,
            String dimensionsJson
    ) {
    }

    private static class ExportJobState {
        private final Object lock = new Object();
        private String exportId;
        private String datasetName;
        private int datasetVersion;
        private DatasetExportFormat format;
        private DatasetExportStatus status;
        private Instant createdAt;
        private Instant startedAt;
        private Instant finishedAt;
        private String checksumSha256;
        private Long fileSizeBytes;
        private String downloadUrl;
        private String manifestUrl;
        private String error;
        private String storageKey;
        private String storageManifestKey;
        private Instant expiresAt;
        private Path localFilePath;
        private Path localManifestPath;
    }
}
