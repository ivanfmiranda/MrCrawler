package com.autocrawler.catalogconsumer.service;

import com.autocrawler.catalogconsumer.domain.entity.DatasetVersionEntity;
import com.autocrawler.catalogconsumer.domain.entity.ImportRunEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartEntity;
import com.autocrawler.catalogconsumer.domain.entity.RawRecordEntity;
import com.autocrawler.catalogconsumer.domain.enums.CodeType;
import com.autocrawler.catalogconsumer.domain.enums.ImportRunStatus;
import com.autocrawler.catalogconsumer.merge.MergeCandidateRecord;
import com.autocrawler.catalogconsumer.merge.MergeKeyResolver;
import com.autocrawler.catalogconsumer.repository.DatasetVersionRepository;
import com.autocrawler.catalogconsumer.repository.ImportRunRepository;
import com.autocrawler.catalogconsumer.repository.PartRepository;
import com.autocrawler.catalogconsumer.repository.RawRecordRepository;
import com.autocrawler.catalogconsumer.service.model.CatalogBuildResult;
import com.autocrawler.catalogconsumer.service.model.ExportResult;
import com.autocrawler.catalogconsumer.service.model.GateEvaluationResult;
import com.autocrawler.catalogconsumer.util.CodeUtils;
import com.autocrawler.catalogconsumer.util.StableHash;
import com.autocrawler.catalogconsumer.util.TextNormalizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ImportDatasetJob {
    private final DatasetVersionRepository datasetVersionRepository;
    private final ImportRunRepository importRunRepository;
    private final RawRecordRepository rawRecordRepository;
    private final PartRepository partRepository;
    private final MergeKeyResolver mergeKeyResolver;
    private final com.autocrawler.catalogconsumer.ingest.DiscoverRecordParser discoverRecordParser;
    private final CatalogBuilderService catalogBuilderService;
    private final GateEngine gateEngine;
    private final CatalogExportService catalogExportService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ImportDatasetJob(
            DatasetVersionRepository datasetVersionRepository,
            ImportRunRepository importRunRepository,
            RawRecordRepository rawRecordRepository,
            PartRepository partRepository,
            MergeKeyResolver mergeKeyResolver,
            com.autocrawler.catalogconsumer.ingest.DiscoverRecordParser discoverRecordParser,
            CatalogBuilderService catalogBuilderService,
            GateEngine gateEngine,
            CatalogExportService catalogExportService,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.datasetVersionRepository = datasetVersionRepository;
        this.importRunRepository = importRunRepository;
        this.rawRecordRepository = rawRecordRepository;
        this.partRepository = partRepository;
        this.mergeKeyResolver = mergeKeyResolver;
        this.discoverRecordParser = discoverRecordParser;
        this.catalogBuilderService = catalogBuilderService;
        this.gateEngine = gateEngine;
        this.catalogExportService = catalogExportService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public ImportRunEntity createQueuedRun(ImportCommand command) {
        Path input = Path.of(command.inputPath()).toAbsolutePath().normalize();
        if (!Files.exists(input)) {
            throw new IllegalArgumentException("Input file does not exist: " + input);
        }
        Instant now = Instant.now(clock);
        String sourceHash = sha256File(input);
        DatasetVersionEntity datasetVersion = datasetVersionRepository
                .findByDatasetNameIgnoreCaseAndDatasetVersionAndMode(command.datasetName(), command.datasetVersion(), command.mode())
                .orElseGet(DatasetVersionEntity::new);
        datasetVersion.setDatasetName(command.datasetName());
        datasetVersion.setDatasetVersion(command.datasetVersion());
        datasetVersion.setMode(command.mode());
        datasetVersion.setSourcePath(input.toString());
        datasetVersion.setSourceHash(sourceHash);
        datasetVersion.setImportedAt(now);
        datasetVersion = datasetVersionRepository.save(datasetVersion);

        ImportRunEntity run = new ImportRunEntity();
        run.setDatasetVersionId(datasetVersion.getId());
        run.setStatus(ImportRunStatus.QUEUED);
        run.setInputPath(input.toString());
        run.setStartedAt(now);
        run.setLinesRead(0);
        run.setRecordsParsed(0);
        run.setRecordsRejected(0);
        run.setCanonicalParts(0);
        run.setRowsOutAll(0);
        run.setRowsOutReady(0);
        return importRunRepository.save(run);
    }

    public void executeQueuedRun(UUID runId, ImportCommand command) {
        ImportRunEntity run = importRunRepository.findById(runId)
                .orElseThrow(() -> new IllegalArgumentException("Run not found: " + runId));
        run.setStatus(ImportRunStatus.RUNNING);
        run.setStartedAt(Instant.now(clock));
        importRunRepository.save(run);

        Map<String, List<MergeCandidateRecord>> groups = new LinkedHashMap<>();
        List<RawRecordEntity> rawBatch = new ArrayList<>();
        long linesRead = 0L;
        long parsed = 0L;
        long rejected = 0L;
        boolean truncated = false;

        try {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(run.getInputPath()), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    linesRead++;
                    if (line.isBlank()) {
                        rejected++;
                        continue;
                    }
                    var record = discoverRecordParser.parseLine(line);
                    if (record == null) {
                        rejected++;
                        continue;
                    }
                    MergeKeyResolver.MergeKey mergeKey = mergeKeyResolver.resolve(record);
                    groups.computeIfAbsent(mergeKey.key(), ignored -> new ArrayList<>())
                            .add(new MergeCandidateRecord(record, mergeKey.key(), mergeKey.reason(), mergeKey.normalizedTitle()));
                    parsed++;

                    if (command.persistRawRecords()) {
                        rawBatch.add(toRawRecord(runId, record, mergeKey, Instant.now(clock)));
                        if (rawBatch.size() >= 200) {
                            rawRecordRepository.saveAll(rawBatch);
                            rawBatch.clear();
                        }
                    }
                    if (command.sampleLimit() > 0 && parsed >= command.sampleLimit()) {
                        truncated = true;
                        break;
                    }
                }
            }
            if (!rawBatch.isEmpty()) {
                rawRecordRepository.saveAll(rawBatch);
                rawBatch.clear();
            }

            CatalogBuildResult buildResult = catalogBuilderService.build(runId, groups);
            List<PartEntity> parts = partRepository.findByLastImportRunId(runId);
            GateEvaluationResult gateResult = gateEngine.evaluate(runId, gateEngine.parseTarget(command.target()), parts);
            DatasetVersionEntity datasetVersion = datasetVersionRepository.findById(run.getDatasetVersionId())
                    .orElseThrow(() -> new IllegalStateException("Dataset version not found for run " + runId));
            ExportResult exportResult = catalogExportService.export(datasetVersion, parts, gateResult);

            run.setStatus(ImportRunStatus.COMPLETED);
            run.setLinesRead(linesRead);
            run.setRecordsParsed(parsed);
            run.setRecordsRejected(rejected);
            run.setCanonicalParts(buildResult.canonicalParts());
            run.setRowsOutAll(exportResult.rowsOutAll());
            run.setRowsOutReady(exportResult.rowsOutReady());
            run.setReportJson(buildReport(command, buildResult, gateResult, exportResult, truncated));
            run.setEndedAt(Instant.now(clock));
            importRunRepository.save(run);
        } catch (Exception e) {
            run.setStatus(ImportRunStatus.FAILED);
            run.setLinesRead(linesRead);
            run.setRecordsParsed(parsed);
            run.setRecordsRejected(rejected);
            run.setErrorMessage(TextNormalizer.compact(e.getMessage()));
            run.setEndedAt(Instant.now(clock));
            run.setReportJson(buildFailureReport(command, e, truncated));
            importRunRepository.save(run);
        }
    }

    private RawRecordEntity toRawRecord(
            UUID importRunId,
            com.autocrawler.catalogconsumer.ingest.DiscoverRecord record,
            MergeKeyResolver.MergeKey mergeKey,
            Instant now
    ) {
        RawRecordEntity entity = new RawRecordEntity();
        entity.setImportRunId(importRunId);
        entity.setSourceRecordId(blankToNull(TextNormalizer.compact(record.getSourceRecordId())));
        entity.setUrl(blankToNull(limit(TextNormalizer.compact(record.getUrl()), 1024)));
        entity.setTitle(blankToNull(limit(TextNormalizer.compact(record.getTitle()), 2000)));
        entity.setChunkPreview(blankToNull(limit(TextNormalizer.compact(record.getChunk()), 2000)));
        entity.setContentType(blankToNull(limit(TextNormalizer.compact(record.getContentType()), 64)));
        entity.setQualityScore(record.getQualityScore());
        entity.setMergeKey(limit(mergeKey.key(), 512));
        entity.setNormalizedTitle(blankToNull(limit(TextNormalizer.compact(mergeKey.normalizedTitle()), 1024)));
        entity.setSignalsJson(extractSignalsJson(record));
        entity.setHasCompleteDimensions(record.getDimensions() != null && record.getDimensions().isComplete());
        entity.setHasUsefulCode(hasUsefulCode(record));
        entity.setCreatedAt(now);
        return entity;
    }

    private String extractSignalsJson(com.autocrawler.catalogconsumer.ingest.DiscoverRecord record) {
        try {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("brandMentions", record.getBrandMentions());
            map.put("vehicleBrands", record.getVehicleBrands());
            map.put("yearsDetected", record.getYearsDetected());
            map.put("modelsDetected", record.getModelsDetected());
            map.put("partKeywords", record.getPartKeywords());
            map.put("partNumbersDetected", record.getPartNumbersDetected());
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            return "{}";
        }
    }

    private boolean hasUsefulCode(com.autocrawler.catalogconsumer.ingest.DiscoverRecord record) {
        for (var code : record.getCodes()) {
            CodeType type = CodeUtils.mapType(code.getType());
            String value = CodeUtils.normalizeCodeValue(type, code.getValue());
            if (CodeUtils.isUseful(type, value, code.getBrand())) {
                return true;
            }
        }
        return false;
    }

    private String buildReport(
            ImportCommand command,
            CatalogBuildResult buildResult,
            GateEvaluationResult gateResult,
            ExportResult exportResult,
            boolean truncated
    ) {
        try {
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("datasetName", command.datasetName());
            report.put("datasetVersion", command.datasetVersion());
            report.put("mode", command.mode().name());
            report.put("target", command.target());
            report.put("canonicalParts", buildResult.canonicalParts());
            report.put("mergeDecisions", buildResult.mergeDecisions());
            report.put("evidenceRows", buildResult.sourceEvidenceRows());
            report.put("gate", gateResult);
            report.put("exportAllPath", exportResult.allPath());
            report.put("exportReadyPath", exportResult.readyPath());
            report.put("truncatedBySampleLimit", truncated);
            if (exportResult.rowsOutAll() == 0) {
                report.put("warning", "rowsOutAll == 0; verify input and gate thresholds");
            }
            return objectMapper.writeValueAsString(report);
        } catch (Exception e) {
            return "{}";
        }
    }

    private String buildFailureReport(ImportCommand command, Exception error, boolean truncated) {
        try {
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("datasetName", command.datasetName());
            report.put("datasetVersion", command.datasetVersion());
            report.put("mode", command.mode().name());
            report.put("target", command.target());
            report.put("truncatedBySampleLimit", truncated);
            report.put("error", TextNormalizer.compact(error.getMessage()));
            return objectMapper.writeValueAsString(report);
        } catch (Exception e) {
            return "{\"error\":\"failed_to_build_failure_report\"}";
        }
    }

    private String sha256File(Path path) {
        try (FileInputStream input = new FileInputStream(path.toFile())) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            byte[] hash = digest.digest();
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return StableHash.sha256Hex(path.toAbsolutePath().toString());
        }
    }

    private static String limit(String value, int maxLength) {
        String safe = TextNormalizer.safe(value);
        if (safe.length() <= maxLength) {
            return safe;
        }
        return safe.substring(0, maxLength);
    }

    private static String blankToNull(String value) {
        String compact = TextNormalizer.compact(value);
        return compact.isBlank() ? null : compact;
    }
}
