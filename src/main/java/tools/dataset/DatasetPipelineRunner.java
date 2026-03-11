package tools.dataset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import tools.dataset.evaluation.EvaluationMetrics;
import tools.dataset.evaluation.ExtractionEvaluator;
import tools.dataset.evaluation.GoldenEvaluationReportWriter;
import tools.dataset.evaluation.GoldenEvaluationRunner;
import tools.dataset.evaluation.GoldenExample;
import tools.dataset.evaluation.GoldenSetLoader;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DatasetPipelineRunner {
    private static final Pattern VERSION_PATTERN = Pattern.compile("(?i).*v(\\d+)\\.jsonl$");
    private static final int TOP_LIMIT = 50;
    private static final int SAMPLE_PER_TYPE = 20;
    private static final int FILTER_SAMPLE_LIMIT = 80;
    private static final int TOP_REMOVED_REASONS_LIMIT = 12;
    private static final int PRODUCT_EVIDENCE_SAMPLE_LIMIT = 80;
    private static final int PRODUCT_EVIDENCE_CANDIDATE_LIMIT = 10;
    private static final int TOP_EVIDENCE_TERMS_LIMIT = 10;

    private DatasetPipelineRunner() {
    }

    public static void main(String[] args) throws Exception {
        long startedNanos = System.nanoTime();
        DatasetCliArgs cli = DatasetCliArgs.parse(args);

        Path input = cli.requirePath("input");
        Path output = cli.requirePath("out");
        Path reportsDir = cli.getPath("reports", Path.of("reports"));
        ExtractionMode mode = ExtractionMode.fromString(
                cli.getString("mode", ExtractionMode.DISCOVER.name()),
                ExtractionMode.DISCOVER
        );
        Set<DatasetTarget> targets = DatasetTarget.parseCsv(cli.getString("targets", DatasetTarget.GENERIC_CATALOG.token()));
        double compatibleMinConfidence = cli.getDouble("compatible-min-confidence", 0.75d);

        Files.createDirectories(reportsDir);
        if (output.getParent() != null) {
            Files.createDirectories(output.getParent());
        }

        ObjectMapper mapper = new ObjectMapper();
        DatasetInspectorCore inspector = new DatasetInspectorCore(mapper);
        DatasetInspectorCore.InspectionReport baseline = inspector.inspect(input);
        Path baselineReportPath = reportsDir.resolve(stem(input) + ".report.json");
        inspector.writeReport(baselineReportPath, baseline);

        ContentTypeClassifier classifier = new ContentTypeClassifier();
        AutomotiveSignalsExtractor signalsExtractor = new AutomotiveSignalsExtractor(mapper);
        CompatibilityEntitiesBuilder entitiesBuilder = new CompatibilityEntitiesBuilder();
        QualityScorer scorer = new QualityScorer();
        TemplateNoiseFilter filter = new TemplateNoiseFilter(
                cli.getInt("placeholder-threshold", 3),
                cli.getDouble("placeholder-density-threshold", 0.08d),
                cli.getDouble("semantic-dedupe-threshold", 0.88d)
        );

        int outputVersionHint = cli.getInt("dataset-version-out", parseVersionHint(output));
        long minUniqueDefault = Math.max(1L, Math.round(baseline.uniqueUrls() * 0.70d));
        Path goldenPath = cli.getPath("golden", null);
        Path goldenSchemaPath = cli.getPath("golden-schema", null);
        boolean goldenEnabled = goldenPath != null && Files.exists(goldenPath);
        boolean applyGoldenGate = goldenEnabled && mode == ExtractionMode.COMPATIBLE;
        Double minGoldenF1Brand = applyGoldenGate
                ? (cli.has("gate-golden-min-f1-brand") ? cli.getDouble("gate-golden-min-f1-brand", 0.70d) : 0.70d)
                : null;
        Double maxGoldenFprBrand = applyGoldenGate
                ? (cli.has("gate-golden-max-fpr-brand") ? cli.getDouble("gate-golden-max-fpr-brand", 0.35d) : 0.35d)
                : null;
        Double minGoldenAccuracyContentType = applyGoldenGate
                ? (cli.has("gate-golden-min-accuracy-content-type")
                ? cli.getDouble("gate-golden-min-accuracy-content-type", 0.85d)
                : 0.85d)
                : null;
        Double minGoldenCoverage = applyGoldenGate
                ? (cli.has("gate-golden-min-coverage")
                ? cli.getDouble("gate-golden-min-coverage", 0.90d)
                : 0.90d)
                : null;
        DatasetQualityGate.Config gateConfig = new DatasetQualityGate.Config(
                cli.getDouble("gate-max-noise", 0.20d),
                cli.getDouble("gate-min-average-score", 0.35d),
                cli.getDouble("gate-max-placeholder", 0.05d),
                cli.getInt("gate-min-unique-urls", (int) Math.min(Integer.MAX_VALUE, minUniqueDefault)),
                cli.getBoolean("gate-fail-low-unique-urls", false),
                minGoldenF1Brand,
                maxGoldenFprBrand,
                minGoldenAccuracyContentType,
                minGoldenCoverage,
                cli.getDouble("gate-ml-min-complete-dimensions-rate", 1.0d),
                cli.getDouble("gate-ml-min-useful-code-rate", 0.0d),
                cli.getBoolean("gate-ml-warn-estimated-dimensions", true)
        );
        DatasetQualityGate qualityGate = new DatasetQualityGate(gateConfig);

        ProcessingState state = process(
                mapper,
                input,
                output.resolveSibling(output.getFileName() + ".tmp"),
                outputVersionHint,
                mode,
                targets,
                compatibleMinConfidence,
                classifier,
                signalsExtractor,
                entitiesBuilder,
                scorer,
                filter
        );

        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("classifier", classifier.ruleSummary());
        rules.put("scorer", scorer.ruleSummary());
        rules.put("filter", filter.ruleSummary());
        rules.put("signals", signalsExtractor.ruleSummary());
        rules.put("entities", entitiesBuilder.ruleSummary());
        Map<String, Object> qualityGateRule = new LinkedHashMap<>();
        qualityGateRule.put("maxNoiseRate", gateConfig.maxNoiseRate());
        qualityGateRule.put("minAverageScore", gateConfig.minAverageScore());
        qualityGateRule.put("maxPlaceholderRate", gateConfig.maxPlaceholderRate());
        qualityGateRule.put("minUniqueUrls", gateConfig.minUniqueUrls());
        qualityGateRule.put("failOnLowUniqueUrls", gateConfig.failOnLowUniqueUrls());
        qualityGateRule.put("minGoldenF1Brand", gateConfig.minGoldenF1Brand());
        qualityGateRule.put("maxGoldenFalsePositiveRateBrand", gateConfig.maxGoldenFalsePositiveRateBrand());
        qualityGateRule.put("minGoldenAccuracyContentType", gateConfig.minGoldenAccuracyContentType());
        qualityGateRule.put("minGoldenCoverage", gateConfig.minGoldenCoverage());
        qualityGateRule.put("minMarketplaceMlCompleteDimensionsRate", gateConfig.minMarketplaceMlCompleteDimensionsRate());
        qualityGateRule.put("minMarketplaceMlUsefulCodeRate", gateConfig.minMarketplaceMlUsefulCodeRate());
        qualityGateRule.put("warnOnMarketplaceMlEstimatedDimensions", gateConfig.warnOnMarketplaceMlEstimatedDimensions());
        rules.put("qualityGate", qualityGateRule);
        rules.put("mode", mode.name());
        rules.put("targets", targets.stream().map(DatasetTarget::token).toList());
        rules.put("compatibleMinConfidence", compatibleMinConfidence);
        rules.put("contract", Map.of(
                "schemaPath", "datasets/schema/dataset.schema.json",
                "compatibilityPolicyPath", "datasets/schema/COMPATIBILITY.md",
                "compatibilityMode", "additive_optional_only"
        ));
        if (goldenEnabled) {
            rules.put("goldenSet", Map.of(
                    "path", goldenPath.toString(),
                    "schemaPath", goldenSchemaPath == null ? "datasets/golden/golden-set.schema.json" : goldenSchemaPath.toString()
            ));
        }
        String configHash = hashOfConfig(mapper, rules);

        ExtractionEvaluator.EvaluationSummary goldenSummary = null;
        Path goldenReportPath = null;
        if (goldenEnabled) {
            List<GoldenExample> goldenExamples = new GoldenSetLoader(mapper).load(goldenPath, goldenSchemaPath);
            Map<String, JsonNode> rowsById = GoldenEvaluationRunner.loadDatasetRowsById(state.tempOutputPath, mapper);
            goldenSummary = new ExtractionEvaluator().evaluate(goldenExamples, rowsById);
            goldenReportPath = new GoldenEvaluationReportWriter(mapper).write(
                    reportsDir,
                    state.outputDatasetVersion <= 0 ? Math.max(1, outputVersionHint) : state.outputDatasetVersion,
                    configHash,
                    output,
                    goldenPath,
                    goldenSummary
            );
        }

        DatasetQualityGate.GoldenMetrics goldenMetrics = goldenSummary == null
                ? null
                : new DatasetQualityGate.GoldenMetrics(
                goldenSummary.metrics().f1Brand(),
                goldenSummary.metrics().falsePositiveRateBrand(),
                goldenSummary.metrics().accuracyContentType(),
                goldenSummary.metrics().coverage()
        );
        DatasetQualityGate.Result gateResult = qualityGate.evaluate(
                new DatasetQualityGate.Metrics(
                        state.keptRows,
                        state.noiseRowsAfterFilter,
                        state.placeholderRowsAfterFilter,
                        state.keptRows == 0 ? 0d : state.totalQualityAfterFilter / state.keptRows,
                        state.uniqueUrlsAfterFilter.size(),
                        state.productRowsAfterFilter,
                        state.productRowsWithCompleteDimensionsAfterFilter,
                        state.productRowsWithUsefulCodeAfterFilter,
                        state.productRowsWithEstimatedDimensionsAfterFilter,
                        targets
                ),
                goldenMetrics
        );

        Path filterReportPath = reportsDir.resolve(stem(output) + ".filter-report.json");
        writeJson(mapper, filterReportPath, state.buildFilterReport(input, output));

        Path outputReportPath = reportsDir.resolve(stem(output) + ".report.json");
        writeJson(
                mapper,
                outputReportPath,
                state.buildOutputReport(
                        input,
                        output,
                        baselineReportPath,
                        filterReportPath,
                        gateResult,
                        goldenReportPath,
                        goldenSummary
                )
        );

        if (!gateResult.passed()) {
            Files.deleteIfExists(state.tempOutputPath);
            throw new IllegalStateException("Dataset quality gate failed: " + String.join(", ", gateResult.failures()));
        }

        Files.move(state.tempOutputPath, output, StandardCopyOption.REPLACE_EXISTING);

        String inputHash = sha256OfFile(input);
        String outputHash = sha256OfFile(output);
        Path manifestPath = output.resolveSibling(stem(output) + ".manifest.json");
        Map<String, Object> manifest = buildManifest(
                input,
                output,
                baselineReportPath,
                outputReportPath,
                filterReportPath,
                goldenReportPath,
                state,
                gateResult,
                rules,
                inputHash,
                outputHash,
                configHash,
                startedNanos
        );
        writeJson(
                mapper,
                manifestPath,
                manifest
        );
        DatasetMetadataRegistrySync.trySync(output, manifest, gateResult);

        Path releaseDir = createReleasePackage(
                output,
                manifestPath,
                outputReportPath,
                filterReportPath,
                goldenReportPath,
                state,
                gateResult,
                goldenSummary,
                mode,
                mapper
        );

        System.out.println("baseline-report: " + baselineReportPath);
        System.out.println("dataset-output: " + output);
        System.out.println("dataset-report: " + outputReportPath);
        System.out.println("filter-report: " + filterReportPath);
        if (goldenReportPath != null) {
            System.out.println("golden-report: " + goldenReportPath);
        }
        System.out.println("manifest: " + manifestPath);
        System.out.println("release-package: " + releaseDir);
        System.out.printf(
                Locale.ROOT,
                "rows in=%d out=%d removed=%d gate=passed%n",
                state.totalLines,
                state.keptRows,
                state.removedRows
        );
    }

    private static ProcessingState process(
            ObjectMapper mapper,
            Path input,
            Path tempOutput,
            int outputVersionHint,
            ExtractionMode mode,
            Set<DatasetTarget> targets,
            double compatibleMinConfidence,
            ContentTypeClassifier classifier,
            AutomotiveSignalsExtractor signalsExtractor,
            CompatibilityEntitiesBuilder entitiesBuilder,
            QualityScorer scorer,
            TemplateNoiseFilter filter
    ) throws Exception {
        ProcessingState state = new ProcessingState(tempOutput, targets);
        if (tempOutput.getParent() != null) {
            Files.createDirectories(tempOutput.getParent());
        }

        try (BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8);
             BufferedWriter writer = Files.newBufferedWriter(tempOutput, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                state.totalLines++;
                JsonNode parsed;
                try {
                    parsed = mapper.readTree(line);
                } catch (Exception e) {
                    state.invalidLines++;
                    state.removedRows++;
                    state.removedByReason.merge("invalid_json", 1L, Long::sum);
                    continue;
                }
                if (!(parsed instanceof ObjectNode row)) {
                    state.invalidLines++;
                    state.removedRows++;
                    state.removedByReason.merge("invalid_json", 1L, Long::sum);
                    continue;
                }

                state.parsedLines++;
                String title = row.path("title").asText("");
                String chunk = row.path("chunk").asText("");
                String url = row.path("url").asText("");
                List<String> terms = readTerms(row.get("terms"));

                int rowVersion = row.path("datasetVersion").asInt(0);
                if (rowVersion > 0 && state.inputDatasetVersion <= 0) {
                    state.inputDatasetVersion = rowVersion;
                }
                if (state.outputDatasetVersion <= 0) {
                    if (outputVersionHint > 0) {
                        state.outputDatasetVersion = outputVersionHint;
                    } else if (rowVersion > 0) {
                        state.outputDatasetVersion = rowVersion + 1;
                    } else {
                        state.outputDatasetVersion = 1;
                    }
                }

                ContentType contentType = classifier.classify(title, chunk, url);
                row.put("contentType", contentType.name());
                row.put("extractionMode", mode.name());

                AutomotiveSignalsExtractor.ExtractionResult extraction = signalsExtractor.extractWithEvidence(
                        title,
                        chunk,
                        terms,
                        contentType,
                        mode
                );
                AutomotiveSignalsExtractor.Signals signals = extraction.signals();
                row.set("signals", signalsExtractor.toJson(signals));

                double qualityScore = round4(scorer.score(chunk, contentType, signals, mode));
                row.put("qualityScore", qualityScore);
                CompatibilityEntitiesBuilder.CompatibilityEntities entities = entitiesBuilder.build(
                        contentType,
                        chunk,
                        signals,
                        qualityScore,
                        mode,
                        compatibleMinConfidence
                );
                if (!entities.vehicleRefs().isEmpty()
                        || !entities.partRefs().isEmpty()
                        || !entities.compatibilityCandidates().isEmpty()) {
                    row.set("entities", mapper.valueToTree(entities));
                }

                state.totalQualityBeforeFilter += qualityScore;
                state.contentTypeBeforeFilter.merge(contentType.name(), 1L, Long::sum);
                state.qualityHistogramBeforeFilter.merge(scorer.histogramBucket(qualityScore), 1L, Long::sum);
                if (!url.isBlank()) {
                    state.uniqueUrlsBeforeFilter.add(url);
                }
                if (contentType == ContentType.PRODUCT) {
                    state.productRows++;
                    if (signals.hasBrandOrYear()) {
                        state.productRowsWithSignals++;
                    }
                    state.captureProductExtractionEvidence(row, extraction.evidence());
                }

                state.captureTypeSample(contentType, row, qualityScore);
                state.captureScoredRows(row, contentType, qualityScore);

                TemplateNoiseFilter.Decision decision = filter.decide(row, contentType);
                if (!decision.keep()) {
                    state.removedRows++;
                    state.removedByReason.merge(decision.reason(), 1L, Long::sum);
                    if (state.removedSamples.size() < FILTER_SAMPLE_LIMIT) {
                        state.removedSamples.add(Map.of(
                                "reason", decision.reason(),
                                "url", url,
                                "contentType", contentType.name(),
                                "qualityScore", qualityScore,
                                "preview", DatasetTextHeuristics.preview(chunk, 220)
                        ));
                    }
                    continue;
                }

                row.put("datasetVersion", state.outputDatasetVersion);
                writer.write(mapper.writeValueAsString(row));
                writer.newLine();

                state.keptRows++;
                state.totalQualityAfterFilter += qualityScore;
                state.contentTypeAfterFilter.merge(contentType.name(), 1L, Long::sum);
                state.qualityHistogramAfterFilter.merge(scorer.histogramBucket(qualityScore), 1L, Long::sum);
                if (!url.isBlank()) {
                    state.uniqueUrlsAfterFilter.add(url);
                }
                if (contentType == ContentType.NOISE) {
                    state.noiseRowsAfterFilter++;
                }
                if (DatasetTextHeuristics.countPlaceholders(chunk) > 0) {
                    state.placeholderRowsAfterFilter++;
                }
                if (contentType == ContentType.PRODUCT) {
                    state.productRowsAfterFilter++;
                    state.productScoreAfterFilter += qualityScore;
                    if (signals.hasCompleteDimensions()) {
                        state.productRowsWithCompleteDimensionsAfterFilter++;
                    }
                    if (signals.hasUsefulCode()) {
                        state.productRowsWithUsefulCodeAfterFilter++;
                    }
                    if (signals.hasEstimatedDimensions()) {
                        state.productRowsWithEstimatedDimensionsAfterFilter++;
                    }
                    List<String> coverageBrands = signals.vehicleBrands() == null ? List.of() : signals.vehicleBrands();
                    LinkedHashSet<String> uniqueBrands = new LinkedHashSet<>(coverageBrands);
                    for (String brand : uniqueBrands) {
                        if (brand == null || brand.isBlank()) {
                            continue;
                        }
                        state.brandCoverage.merge(brand.toLowerCase(Locale.ROOT), 1L, Long::sum);
                    }
                }
            }
        }
        return state;
    }

    private static Map<String, Object> buildManifest(
            Path input,
            Path output,
            Path baselineReport,
            Path outputReport,
            Path filterReport,
            Path goldenReport,
            ProcessingState state,
            DatasetQualityGate.Result gate,
            Map<String, Object> rules,
            String inputHash,
            String outputHash,
            String configHash,
            long startedNanos
    ) {
        long durationMs = Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schemaVersion", 1);
        manifest.put("generatedAt", Instant.now().toString());
        manifest.put("datasetVersion", state.outputDatasetVersion);
        manifest.put("lineage", Map.of(
                "inputDatasetVersion", state.inputDatasetVersion,
                "outputDatasetVersion", state.outputDatasetVersion,
                "tsPreserved", true,
                "runIdPreserved", true
        ));
        manifest.put("input", Map.of(
                "path", input.toString(),
                "rows", state.totalLines,
                "sha256", inputHash
        ));
        manifest.put("output", Map.of(
                "path", output.toString(),
                "rows", state.keptRows,
                "sha256", outputHash
        ));
        manifest.put("hashes", Map.of(
                "inputHash", inputHash,
                "configHash", configHash,
                "outputHash", outputHash
        ));
        manifest.put("rules", rules);
        manifest.put("gate", Map.of(
                "passed", gate.passed(),
                "failures", gate.failures(),
                "warnings", gate.warnings(),
                "metrics", gate.metrics()
        ));
        Map<String, Object> reports = new LinkedHashMap<>();
        reports.put("baselineReport", baselineReport.toString());
        reports.put("datasetReport", outputReport.toString());
        reports.put("filterReport", filterReport.toString());
        if (goldenReport != null) {
            reports.put("goldenReport", goldenReport.toString());
        }
        manifest.put("reports", reports);
        manifest.put("run", Map.of(
                "startedAt", Instant.now().minusMillis(durationMs).toString(),
                "finishedAt", Instant.now().toString(),
                "durationMs", durationMs
        ));
        return manifest;
    }

    private static Map<String, Object> orderedContentTypeMap(Map<String, Long> counts) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (ContentType value : ContentType.values()) {
            out.put(value.name(), counts.getOrDefault(value.name(), 0L));
        }
        return new LinkedHashMap<>(out);
    }

    private static Map<String, Object> orderedHistogramMap(Map<String, Long> counts) {
        List<String> order = List.of("0.0-0.2", "0.2-0.4", "0.4-0.6", "0.6-0.8", "0.8-1.0");
        Map<String, Long> out = new LinkedHashMap<>();
        for (String bucket : order) {
            out.put(bucket, counts.getOrDefault(bucket, 0L));
        }
        return new LinkedHashMap<>(out);
    }

    private static Map<String, Long> topCounts(Map<String, Long> input, int limit) {
        List<Map.Entry<String, Long>> entries = new ArrayList<>(input.entrySet());
        entries.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey()));
        Map<String, Long> out = new LinkedHashMap<>();
        int max = Math.min(Math.max(0, limit), entries.size());
        for (int i = 0; i < max; i++) {
            Map.Entry<String, Long> entry = entries.get(i);
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static Path createReleasePackage(
            Path outputPath,
            Path manifestPath,
            Path reportPath,
            Path filterReportPath,
            Path goldenReportPath,
            ProcessingState state,
            DatasetQualityGate.Result gate,
            ExtractionEvaluator.EvaluationSummary goldenSummary,
            ExtractionMode mode,
            ObjectMapper mapper
    ) throws Exception {
        int version = Math.max(1, state.outputDatasetVersion);
        String versionTag = "v" + String.format(Locale.ROOT, "%04d", version);
        Path parent = outputPath.getParent() == null ? Path.of("datasets") : outputPath.getParent();
        Path releaseDir = parent.resolve(versionTag);
        Files.createDirectories(releaseDir);

        Path datasetOut = releaseDir.resolve(outputPath.getFileName().toString());
        Path manifestOut = releaseDir.resolve(manifestPath.getFileName().toString());
        Path reportOut = releaseDir.resolve(reportPath.getFileName().toString());
        Path filterOut = releaseDir.resolve(filterReportPath.getFileName().toString());
        Path goldenOut = goldenReportPath == null ? null : releaseDir.resolve(goldenReportPath.getFileName().toString());
        Path readmeOut = releaseDir.resolve("README.md");

        Files.copy(outputPath, datasetOut, StandardCopyOption.REPLACE_EXISTING);
        Files.copy(manifestPath, manifestOut, StandardCopyOption.REPLACE_EXISTING);
        Files.copy(reportPath, reportOut, StandardCopyOption.REPLACE_EXISTING);
        Files.copy(filterReportPath, filterOut, StandardCopyOption.REPLACE_EXISTING);
        if (goldenOut != null && Files.exists(goldenReportPath)) {
            Files.copy(goldenReportPath, goldenOut, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.writeString(
                readmeOut,
                buildReleaseReadme(versionTag, state, gate, datasetOut, manifestOut, reportOut, filterOut, goldenOut, goldenSummary, mode),
                StandardCharsets.UTF_8
        );
        createModeLayerPackage(releaseDir, outputPath, mode, mapper);
        return releaseDir;
    }

    private static String buildReleaseReadme(
            String versionTag,
            ProcessingState state,
            DatasetQualityGate.Result gate,
            Path datasetPath,
            Path manifestPath,
            Path reportPath,
            Path filterReportPath,
            Path goldenReportPath,
            ExtractionEvaluator.EvaluationSummary goldenSummary,
            ExtractionMode mode
    ) {
        double productRate = state.keptRows == 0 ? 0d : state.productRowsAfterFilter / (double) state.keptRows;
        double avgProductScore = state.productRowsAfterFilter == 0 ? 0d : state.productScoreAfterFilter / state.productRowsAfterFilter;
        double dimensionsCompleteRate = state.productRowsAfterFilter == 0
                ? 0d
                : state.productRowsWithCompleteDimensionsAfterFilter / (double) state.productRowsAfterFilter;
        double usefulCodeRate = state.productRowsAfterFilter == 0
                ? 0d
                : state.productRowsWithUsefulCodeAfterFilter / (double) state.productRowsAfterFilter;
        String modeTag = mode == null ? ExtractionMode.DISCOVER.name() : mode.name();
        StringBuilder sb = new StringBuilder();
        sb.append("# Dataset Release ").append(versionTag).append("\n\n");
        sb.append("## Files\n");
        sb.append("- `").append(datasetPath.getFileName()).append("`\n");
        sb.append("- `").append(manifestPath.getFileName()).append("`\n");
        sb.append("- `").append(reportPath.getFileName()).append("`\n");
        sb.append("- `").append(filterReportPath.getFileName()).append("`\n");
        if (goldenReportPath != null) {
            sb.append("- `").append(goldenReportPath.getFileName()).append("`\n");
        }
        sb.append("\n");
        sb.append("## Extraction Mode\n");
        sb.append("- Current run mode: `").append(modeTag).append("`\n");
        sb.append("- Layer package: `").append(modeTag.toLowerCase(Locale.ROOT)).append("/`\n\n");
        sb.append("## Quality Snapshot\n");
        sb.append("- Gate passed: `").append(gate.passed()).append("`\n");
        sb.append("- Rows in/out: `").append(state.totalLines).append("` / `").append(state.keptRows).append("`\n");
        sb.append("- Removed rows: `").append(state.removedRows).append("`\n");
        sb.append("- Product rate: `").append(String.format(Locale.ROOT, "%.2f%%", productRate * 100d)).append("`\n");
        sb.append("- Avg score (all): `").append(String.format(Locale.ROOT, "%.4f", state.keptRows == 0 ? 0d : state.totalQualityAfterFilter / state.keptRows)).append("`\n");
        sb.append("- Avg score (PRODUCT): `").append(String.format(Locale.ROOT, "%.4f", avgProductScore)).append("`\n");
        sb.append("- PRODUCT com dimensoes completas: `").append(String.format(Locale.ROOT, "%.2f%%", dimensionsCompleteRate * 100d)).append("`\n");
        sb.append("- PRODUCT com codigo util: `").append(String.format(Locale.ROOT, "%.2f%%", usefulCodeRate * 100d)).append("`\n");
        sb.append("- Signals coverage (PRODUCT brand/year): `")
                .append(String.format(Locale.ROOT, "%.2f%%", state.productRows == 0 ? 0d : state.productRowsWithSignals * 100d / state.productRows))
                .append("`\n\n");
        sb.append("## Evaluation Metrics\n");
        sb.append("Golden set compares stable IDs across versions to measure extraction consistency.\n");
        sb.append("Metrics:\n");
        sb.append("- Brand/Year/Part: precision, recall and F1.\n");
        sb.append("- Content type: accuracy.\n");
        sb.append("- Version-over-version comparison: run the same golden file on each dataset release.\n\n");
        if (goldenSummary != null && goldenReportPath != null) {
            EvaluationMetrics metrics = goldenSummary.metrics();
            sb.append("Current evaluation (`").append(goldenReportPath.getFileName()).append("`):\n");
            sb.append("- Evaluated examples: `").append(goldenSummary.matchedExamples()).append("` / `").append(goldenSummary.goldenExamples()).append("`\n");
            sb.append("- Coverage: `").append(String.format(Locale.ROOT, "%.4f", metrics.coverage())).append("`\n");
            sb.append("- F1 brand: `").append(String.format(Locale.ROOT, "%.4f", metrics.f1Brand())).append("`\n");
            sb.append("- False positive rate brand: `").append(String.format(Locale.ROOT, "%.4f", metrics.falsePositiveRateBrand())).append("`\n");
            sb.append("- F1 year: `").append(String.format(Locale.ROOT, "%.4f", metrics.f1Year())).append("`\n");
            sb.append("- F1 part: `").append(String.format(Locale.ROOT, "%.4f", metrics.f1Part())).append("`\n");
            sb.append("- Accuracy contentType: `").append(String.format(Locale.ROOT, "%.4f", metrics.accuracyContentType())).append("`\n\n");
        } else {
            sb.append("Golden evaluation was not executed for this release.\n\n");
        }
        sb.append("## Contract\n");
        sb.append("- Schema: `datasets/schema/dataset.schema.json`\n");
        sb.append("- Compatibility policy: `datasets/schema/COMPATIBILITY.md`\n");
        return sb.toString();
    }

    private static void createModeLayerPackage(
            Path releaseDir,
            Path outputPath,
            ExtractionMode mode,
            ObjectMapper mapper
    ) throws Exception {
        ExtractionMode safeMode = mode == null ? ExtractionMode.DISCOVER : mode;
        String modeToken = safeMode.name().toLowerCase(Locale.ROOT);
        String baseStem = baseDatasetStem(outputPath);

        Path layerDir = releaseDir.resolve(modeToken);
        Files.createDirectories(layerDir);

        if (safeMode == ExtractionMode.COMPATIBLE) {
            Path datasetFile = layerDir.resolve(baseStem + ".compatible.jsonl");
            Path entitiesFile = layerDir.resolve("entities.compatible.jsonl");
            Path graphEdgesFile = layerDir.resolve("graph_edges.compatible.jsonl");
            Path readmeFile = layerDir.resolve("README.md");

            Files.copy(outputPath, datasetFile, StandardCopyOption.REPLACE_EXISTING);
            writeCompatibleLayer(outputPath, entitiesFile, graphEdgesFile, mapper);
            Files.writeString(readmeFile, buildModeLayerReadme(safeMode, datasetFile, List.of(entitiesFile, graphEdgesFile)), StandardCharsets.UTF_8);
            return;
        }

        Path datasetFile = layerDir.resolve(baseStem + ".discover.jsonl");
        Path signalsFile = layerDir.resolve("signals.discover.jsonl");
        Path readmeFile = layerDir.resolve("README.md");
        Files.copy(outputPath, datasetFile, StandardCopyOption.REPLACE_EXISTING);
        writeDiscoverLayer(outputPath, signalsFile, mapper);
        Files.writeString(readmeFile, buildModeLayerReadme(safeMode, datasetFile, List.of(signalsFile)), StandardCharsets.UTF_8);
    }

    private static void writeDiscoverLayer(Path sourceDataset, Path signalsOut, ObjectMapper mapper) throws Exception {
        try (BufferedReader reader = Files.newBufferedReader(sourceDataset, StandardCharsets.UTF_8);
             BufferedWriter writer = Files.newBufferedWriter(signalsOut, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode row;
                try {
                    row = mapper.readTree(line);
                } catch (Exception ignored) {
                    continue;
                }
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("id", row.path("id").asText(""));
                payload.put("url", row.path("url").asText(""));
                payload.put("contentType", row.path("contentType").asText(""));
                payload.put("qualityScore", row.path("qualityScore").asDouble(0d));
                payload.put("signals", row.path("signals"));
                writer.write(mapper.writeValueAsString(payload));
                writer.newLine();
            }
        }
    }

    private static void writeCompatibleLayer(
            Path sourceDataset,
            Path entitiesOut,
            Path graphEdgesOut,
            ObjectMapper mapper
    ) throws Exception {
        try (BufferedReader reader = Files.newBufferedReader(sourceDataset, StandardCharsets.UTF_8);
             BufferedWriter entitiesWriter = Files.newBufferedWriter(entitiesOut, StandardCharsets.UTF_8);
             BufferedWriter edgesWriter = Files.newBufferedWriter(graphEdgesOut, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode row;
                try {
                    row = mapper.readTree(line);
                } catch (Exception ignored) {
                    continue;
                }
                JsonNode entitiesNode = row.path("entities");
                if (!entitiesNode.isObject()) {
                    continue;
                }
                JsonNode candidates = entitiesNode.path("compatibilityCandidates");
                if (!candidates.isArray() || candidates.isEmpty()) {
                    continue;
                }

                Map<String, Object> entityPayload = new LinkedHashMap<>();
                entityPayload.put("id", row.path("id").asText(""));
                entityPayload.put("url", row.path("url").asText(""));
                entityPayload.put("contentType", row.path("contentType").asText(""));
                entityPayload.put("qualityScore", row.path("qualityScore").asDouble(0d));
                entityPayload.put("vehicleBrands", row.path("signals").path("vehicleBrands"));
                entityPayload.put("entities", entitiesNode);
                entitiesWriter.write(mapper.writeValueAsString(entityPayload));
                entitiesWriter.newLine();

                for (JsonNode candidate : candidates) {
                    Map<String, Object> edge = new LinkedHashMap<>();
                    edge.put("id", row.path("id").asText(""));
                    edge.put("url", row.path("url").asText(""));
                    edge.put("confidence", candidate.path("confidence").asDouble(0d));
                    edge.put("vehicleBrand", candidate.path("vehicleRef").path("brand").asText(""));
                    edge.put("vehicleModel", candidate.path("vehicleRef").path("model").asText(""));
                    edge.put("vehicleYears", candidate.path("vehicleRef").path("years"));
                    edge.put("partCategory", candidate.path("partRef").path("category").asText(""));
                    edge.put("partKeywords", candidate.path("partRef").path("keywords"));
                    edge.put("sku", candidate.path("partRef").path("sku").asText(""));
                    edgesWriter.write(mapper.writeValueAsString(edge));
                    edgesWriter.newLine();
                }
            }
        }
    }

    private static String buildModeLayerReadme(ExtractionMode mode, Path datasetFile, List<Path> extraFiles) {
        ExtractionMode safeMode = mode == null ? ExtractionMode.DISCOVER : mode;
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(safeMode.name()).append(" Layer\n\n");
        if (safeMode == ExtractionMode.COMPATIBLE) {
            sb.append("Camada orientada a alta precisao para compatibilidade veiculo<->peca.\n\n");
        } else {
            sb.append("Camada orientada a alta cobertura para search, embedding e enriquecimento.\n\n");
        }
        sb.append("## Files\n");
        sb.append("- `").append(datasetFile.getFileName()).append("`\n");
        for (Path extra : extraFiles) {
            sb.append("- `").append(extra.getFileName()).append("`\n");
        }
        return sb.toString();
    }

    private static String baseDatasetStem(Path outputPath) {
        String base = stem(outputPath);
        if (base.endsWith(".discover")) {
            return base.substring(0, base.length() - ".discover".length());
        }
        if (base.endsWith(".compatible")) {
            return base.substring(0, base.length() - ".compatible".length());
        }
        return base;
    }

    private static void writeJson(ObjectMapper mapper, Path path, Map<String, Object> payload) throws Exception {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(path, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(payload));
    }

    private static String stem(Path path) {
        String file = path.getFileName() == null ? "dataset" : path.getFileName().toString();
        return file.endsWith(".jsonl") ? file.substring(0, file.length() - 6) : file;
    }

    private static int parseVersionHint(Path path) {
        if (path == null || path.getFileName() == null) {
            return -1;
        }
        Matcher matcher = VERSION_PATTERN.matcher(path.getFileName().toString());
        if (!matcher.matches()) {
            return -1;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static List<String> readTerms(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> terms = new ArrayList<>();
        for (JsonNode value : node) {
            String term = value.asText("");
            if (term == null || term.isBlank()) {
                continue;
            }
            terms.add(term);
        }
        return terms;
    }

    private static double round4(double value) {
        return Math.round(value * 10_000d) / 10_000d;
    }

    private static String sha256OfFile(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        byte[] hash = digest.digest();
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String hashOfConfig(ObjectMapper mapper, Map<String, Object> config) throws Exception {
        ObjectMapper ordered = mapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        String json = ordered.writeValueAsString(config);
        return DatasetTextHeuristics.sha256Hex(json);
    }

    private static final class ProcessingState {
        private final Path tempOutputPath;
        private final Set<DatasetTarget> targets;
        private long totalLines = 0L;
        private long parsedLines = 0L;
        private long invalidLines = 0L;
        private long removedRows = 0L;
        private long keptRows = 0L;
        private int inputDatasetVersion = -1;
        private int outputDatasetVersion = -1;

        private long productRows = 0L;
        private long productRowsWithSignals = 0L;
        private long productRowsAfterFilter = 0L;
        private long productRowsWithCompleteDimensionsAfterFilter = 0L;
        private long productRowsWithUsefulCodeAfterFilter = 0L;
        private long productRowsWithEstimatedDimensionsAfterFilter = 0L;
        private double productScoreAfterFilter = 0d;
        private double totalQualityBeforeFilter = 0d;
        private double totalQualityAfterFilter = 0d;
        private long noiseRowsAfterFilter = 0L;
        private long placeholderRowsAfterFilter = 0L;

        private final Map<String, Long> contentTypeBeforeFilter = new LinkedHashMap<>();
        private final Map<String, Long> contentTypeAfterFilter = new LinkedHashMap<>();
        private final Map<String, Long> qualityHistogramBeforeFilter = new LinkedHashMap<>();
        private final Map<String, Long> qualityHistogramAfterFilter = new LinkedHashMap<>();
        private final Map<String, Long> removedByReason = new LinkedHashMap<>();
        private final Map<String, Long> brandCoverage = new LinkedHashMap<>();
        private final Map<String, Long> codeStrategyHits = new LinkedHashMap<>();
        private final Map<String, Long> dimensionStrategyHits = new LinkedHashMap<>();
        private final Map<String, Long> codeEvidenceTerms = new LinkedHashMap<>();
        private final Map<String, Long> dimensionEvidenceTerms = new LinkedHashMap<>();
        private final Map<String, List<Map<String, Object>>> samplesByType = new LinkedHashMap<>();
        private final List<Map<String, Object>> removedSamples = new ArrayList<>();
        private final List<Map<String, Object>> productExtractionEvidenceSamples = new ArrayList<>();
        private final Set<String> uniqueUrlsBeforeFilter = new LinkedHashSet<>();
        private final Set<String> uniqueUrlsAfterFilter = new LinkedHashSet<>();
        private final PriorityQueue<RowScore> bestRows = new PriorityQueue<>(Comparator.comparingDouble(RowScore::score));
        private final PriorityQueue<RowScore> worstRows = new PriorityQueue<>(Comparator.comparingDouble(RowScore::score).reversed());

        private ProcessingState(Path tempOutputPath, Set<DatasetTarget> targets) {
            this.tempOutputPath = tempOutputPath;
            if (targets == null || targets.isEmpty()) {
                this.targets = Set.of(DatasetTarget.GENERIC_CATALOG);
            } else {
                this.targets = new LinkedHashSet<>(targets);
            }
            for (ContentType type : ContentType.values()) {
                samplesByType.put(type.name(), new ArrayList<>());
            }
        }

        private void captureProductExtractionEvidence(
                ObjectNode row,
                AutomotiveSignalsExtractor.ExtractionEvidence evidence
        ) {
            if (evidence == null) {
                return;
            }
            mergeStrategyHits(codeStrategyHits, evidence.codeStrategyHits());
            mergeStrategyHits(dimensionStrategyHits, evidence.dimensionStrategyHits());
            captureEvidenceTerms(codeEvidenceTerms, evidence.codeCandidates());
            captureDimensionEvidenceTerms(dimensionEvidenceTerms, evidence.dimensionCandidates());

            if (productExtractionEvidenceSamples.size() >= PRODUCT_EVIDENCE_SAMPLE_LIMIT) {
                return;
            }
            List<Map<String, Object>> topCodes = topCodeCandidates(evidence.codeCandidates(), PRODUCT_EVIDENCE_CANDIDATE_LIMIT);
            List<Map<String, Object>> topDimensions = topDimensionCandidates(evidence.dimensionCandidates(), PRODUCT_EVIDENCE_CANDIDATE_LIMIT);
            if (topCodes.isEmpty() && topDimensions.isEmpty()) {
                return;
            }
            Map<String, Object> sample = new LinkedHashMap<>();
            sample.put("id", row.path("id").asText(""));
            sample.put("url", row.path("url").asText(""));
            sample.put("title", row.path("title").asText(""));
            sample.put("codeCandidates", topCodes);
            sample.put("dimensionCandidates", topDimensions);
            productExtractionEvidenceSamples.add(sample);
        }

        private static void mergeStrategyHits(Map<String, Long> aggregate, Map<String, Integer> partial) {
            if (partial == null || partial.isEmpty()) {
                return;
            }
            for (Map.Entry<String, Integer> entry : partial.entrySet()) {
                String key = entry.getKey();
                Integer value = entry.getValue();
                if (key == null || key.isBlank() || value == null || value <= 0) {
                    continue;
                }
                aggregate.merge(key, value.longValue(), Long::sum);
            }
        }

        private static void captureEvidenceTerms(
                Map<String, Long> aggregate,
                List<tools.dataset.signals.PartCodesNormalizer.CodeCandidate> candidates
        ) {
            if (candidates == null || candidates.isEmpty()) {
                return;
            }
            for (tools.dataset.signals.PartCodesNormalizer.CodeCandidate candidate : candidates) {
                if (candidate == null || candidate.normalizedValue() == null || candidate.normalizedValue().isBlank()) {
                    continue;
                }
                String source = DatasetTextHeuristics.safe(candidate.source());
                String strategy = DatasetTextHeuristics.safe(candidate.strategy());
                String label = candidate.normalizedValue()
                        + " | " + strategy
                        + " | " + source;
                aggregate.merge(label, 1L, Long::sum);
            }
        }

        private static void captureDimensionEvidenceTerms(
                Map<String, Long> aggregate,
                List<tools.dataset.signals.DimensionsNormalizer.DimensionCandidate> candidates
        ) {
            if (candidates == null || candidates.isEmpty()) {
                return;
            }
            for (tools.dataset.signals.DimensionsNormalizer.DimensionCandidate candidate : candidates) {
                if (candidate == null || candidate.normalizedValue() == null || candidate.normalizedValue().isBlank()) {
                    continue;
                }
                String source = DatasetTextHeuristics.safe(candidate.source());
                String strategy = DatasetTextHeuristics.safe(candidate.strategy());
                String field = DatasetTextHeuristics.safe(candidate.field());
                String label = field + "=" + candidate.normalizedValue()
                        + " | " + strategy
                        + " | " + source;
                aggregate.merge(label, 1L, Long::sum);
            }
        }

        private static List<Map<String, Object>> topCodeCandidates(
                List<tools.dataset.signals.PartCodesNormalizer.CodeCandidate> candidates,
                int limit
        ) {
            if (candidates == null || candidates.isEmpty() || limit <= 0) {
                return List.of();
            }
            List<tools.dataset.signals.PartCodesNormalizer.CodeCandidate> sorted = new ArrayList<>(candidates);
            sorted.sort(Comparator
                    .comparingDouble(tools.dataset.signals.PartCodesNormalizer.CodeCandidate::confidence).reversed()
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.normalizedValue()))
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.rawCandidate()))
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.strategy()))
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.source())));
            List<Map<String, Object>> out = new ArrayList<>();
            int max = Math.min(limit, sorted.size());
            for (int i = 0; i < max; i++) {
                tools.dataset.signals.PartCodesNormalizer.CodeCandidate candidate = sorted.get(i);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("rawCandidate", candidate.rawCandidate());
                entry.put("normalizedValue", candidate.normalizedValue());
                entry.put("type", candidate.type());
                entry.put("strategy", candidate.strategy());
                entry.put("source", candidate.source());
                entry.put("confidence", candidate.confidence());
                entry.put("provenance", candidate.provenance());
                out.add(entry);
            }
            return out;
        }

        private static List<Map<String, Object>> topDimensionCandidates(
                List<tools.dataset.signals.DimensionsNormalizer.DimensionCandidate> candidates,
                int limit
        ) {
            if (candidates == null || candidates.isEmpty() || limit <= 0) {
                return List.of();
            }
            List<tools.dataset.signals.DimensionsNormalizer.DimensionCandidate> sorted = new ArrayList<>(candidates);
            sorted.sort(Comparator
                    .comparingDouble(tools.dataset.signals.DimensionsNormalizer.DimensionCandidate::confidence).reversed()
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.field()))
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.normalizedValue()))
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.rawCandidate()))
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.strategy()))
                    .thenComparing(candidate -> DatasetTextHeuristics.safe(candidate.source())));
            List<Map<String, Object>> out = new ArrayList<>();
            int max = Math.min(limit, sorted.size());
            for (int i = 0; i < max; i++) {
                tools.dataset.signals.DimensionsNormalizer.DimensionCandidate candidate = sorted.get(i);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("rawCandidate", candidate.rawCandidate());
                entry.put("normalizedValue", candidate.normalizedValue());
                entry.put("field", candidate.field());
                entry.put("strategy", candidate.strategy());
                entry.put("source", candidate.source());
                entry.put("confidence", candidate.confidence());
                out.add(entry);
            }
            return out;
        }

        private void captureTypeSample(ContentType type, ObjectNode row, double qualityScore) {
            List<Map<String, Object>> samples = samplesByType.computeIfAbsent(type.name(), ignored -> new ArrayList<>());
            if (samples.size() >= SAMPLE_PER_TYPE) {
                return;
            }
            samples.add(Map.of(
                    "id", row.path("id").asText(""),
                    "url", row.path("url").asText(""),
                    "qualityScore", qualityScore,
                    "preview", DatasetTextHeuristics.preview(row.path("chunk").asText(""), 220)
            ));
        }

        private void captureScoredRows(ObjectNode row, ContentType type, double qualityScore) {
            RowScore score = new RowScore(
                    qualityScore,
                    Map.of(
                            "id", row.path("id").asText(""),
                            "url", row.path("url").asText(""),
                            "contentType", type.name(),
                            "qualityScore", qualityScore,
                            "preview", DatasetTextHeuristics.preview(row.path("chunk").asText(""), 220)
                    )
            );
            bestRows.offer(score);
            if (bestRows.size() > TOP_LIMIT) {
                bestRows.poll();
            }
            worstRows.offer(score);
            if (worstRows.size() > TOP_LIMIT) {
                worstRows.poll();
            }
        }

        private Map<String, Object> buildFilterReport(Path input, Path output) {
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("generatedAt", Instant.now().toString());
            report.put("inputPath", input.toString());
            report.put("outputPath", output.toString());
            report.put("totalRows", totalLines);
            report.put("keptRows", keptRows);
            report.put("removedRows", removedRows);
            report.put("invalidRows", invalidLines);
            report.put("removedRate", totalLines == 0 ? 0d : removedRows / (double) totalLines);
            report.put("removedByReason", removedByReason);
            report.put("topRemovedReasons", topCounts(removedByReason, TOP_REMOVED_REASONS_LIMIT));
            report.put("samples", removedSamples);
            return report;
        }

        private Map<String, Object> buildOutputReport(
                Path input,
                Path output,
                Path baselineReportPath,
                Path filterReportPath,
                DatasetQualityGate.Result gate,
                Path goldenReportPath,
                ExtractionEvaluator.EvaluationSummary goldenSummary
        ) {
            double avgBefore = parsedLines == 0 ? 0d : totalQualityBeforeFilter / parsedLines;
            double avgAfter = keptRows == 0 ? 0d : totalQualityAfterFilter / keptRows;
            double productSignalCoverage = productRows == 0 ? 0d : productRowsWithSignals / (double) productRows;
            double avgProductScore = productRowsAfterFilter == 0 ? 0d : productScoreAfterFilter / productRowsAfterFilter;
            double productRate = keptRows == 0 ? 0d : productRowsAfterFilter / (double) keptRows;
            double productDimensionsCompleteRate = productRowsAfterFilter == 0
                    ? 0d
                    : productRowsWithCompleteDimensionsAfterFilter / (double) productRowsAfterFilter;
            double productUsefulCodeRate = productRowsAfterFilter == 0
                    ? 0d
                    : productRowsWithUsefulCodeAfterFilter / (double) productRowsAfterFilter;
            double productEstimatedDimensionsRate = productRowsAfterFilter == 0
                    ? 0d
                    : productRowsWithEstimatedDimensionsAfterFilter / (double) productRowsAfterFilter;

            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("generatedAt", Instant.now().toString());
            summary.put("inputPath", input.toString());
            summary.put("outputPath", output.toString());
            summary.put("totalLines", totalLines);
            summary.put("parsedLines", parsedLines);
            summary.put("invalidLines", invalidLines);
            summary.put("keptRows", keptRows);
            summary.put("removedRows", removedRows);
            summary.put("outputDatasetVersion", outputDatasetVersion);
            summary.put("baselineReport", baselineReportPath.toString());
            summary.put("filterReport", filterReportPath.toString());
            if (goldenReportPath != null) {
                summary.put("goldenReport", goldenReportPath.toString());
            }
            summary.put("contentTypeDistributionBeforeFilter", orderedContentTypeMap(contentTypeBeforeFilter));
            summary.put("contentTypeDistributionAfterFilter", orderedContentTypeMap(contentTypeAfterFilter));
            summary.put("contentTypeSamples", samplesByType);
            summary.put("qualityScoreHistogramBeforeFilter", orderedHistogramMap(qualityHistogramBeforeFilter));
            summary.put("qualityScoreHistogramAfterFilter", orderedHistogramMap(qualityHistogramAfterFilter));
            summary.put("averageQualityScoreBeforeFilter", avgBefore);
            summary.put("averageQualityScoreAfterFilter", avgAfter);
            summary.put("averageQualityScoreProduct", avgProductScore);
            summary.put("productRate", productRate);
            summary.put("targets", targets.stream().map(DatasetTarget::token).toList());
            summary.put("topChunksHighQuality", topRows(bestRows, true));
            summary.put("topChunksLowQuality", topRows(worstRows, false));
            summary.put("topRemovedReasons", topCounts(removedByReason, TOP_REMOVED_REASONS_LIMIT));
            summary.put("brandCoverage", buildBrandCoverage());
            summary.put("signalsCoverage", Map.of(
                    "productRows", productRows,
                    "productRowsWithBrandOrYear", productRowsWithSignals,
                    "coverage", productSignalCoverage,
                    "productRowsAfterFilter", productRowsAfterFilter,
                    "productRowsWithCompleteDimensions", productRowsWithCompleteDimensionsAfterFilter,
                    "productRowsWithUsefulCodes", productRowsWithUsefulCodeAfterFilter,
                    "productRowsWithEstimatedDimensions", productRowsWithEstimatedDimensionsAfterFilter,
                    "completeDimensionsRate", productDimensionsCompleteRate,
                    "usefulCodeRate", productUsefulCodeRate,
                    "estimatedDimensionsRate", productEstimatedDimensionsRate
            ));
            Map<String, Object> extractionDebug = new LinkedHashMap<>();
            extractionDebug.put("sampleLimit", PRODUCT_EVIDENCE_SAMPLE_LIMIT);
            extractionDebug.put("candidateLimitPerProduct", PRODUCT_EVIDENCE_CANDIDATE_LIMIT);
            extractionDebug.put("sampledProducts", productExtractionEvidenceSamples.size());
            extractionDebug.put("codeStrategyHits", topCounts(codeStrategyHits, codeStrategyHits.size()));
            extractionDebug.put("dimensionStrategyHits", topCounts(dimensionStrategyHits, dimensionStrategyHits.size()));
            extractionDebug.put("topCodeCandidates", topCounts(codeEvidenceTerms, TOP_EVIDENCE_TERMS_LIMIT));
            extractionDebug.put("topDimensionCandidates", topCounts(dimensionEvidenceTerms, TOP_EVIDENCE_TERMS_LIMIT));
            extractionDebug.put("samplesByProduct", productExtractionEvidenceSamples);
            summary.put("signalExtractionDebug", extractionDebug);
            summary.put("gate", Map.of(
                    "passed", gate.passed(),
                    "failures", gate.failures(),
                    "warnings", gate.warnings(),
                    "metrics", gate.metrics()
            ));
            if (goldenSummary != null) {
                summary.put("goldenEvaluation", Map.of(
                        "goldenExamples", goldenSummary.goldenExamples(),
                        "matchedExamples", goldenSummary.matchedExamples(),
                        "missingExamples", goldenSummary.missingExamples(),
                        "metrics", goldenSummary.metrics().toMap()
                ));
            }
            return summary;
        }

        private List<Map<String, Object>> buildBrandCoverage() {
            List<Map.Entry<String, Long>> entries = new ArrayList<>(brandCoverage.entrySet());
            entries.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                    .thenComparing(Map.Entry.comparingByKey()));
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map.Entry<String, Long> entry : entries) {
                double rate = productRowsAfterFilter == 0 ? 0d : entry.getValue() / (double) productRowsAfterFilter;
                out.add(Map.of(
                        "brand", entry.getKey(),
                        "chunks", entry.getValue(),
                        "rateWithinProduct", rate
                ));
            }
            return out;
        }

        private static List<Map<String, Object>> topRows(PriorityQueue<RowScore> queue, boolean descending) {
            List<RowScore> rows = new ArrayList<>(queue);
            rows.sort(descending
                    ? Comparator.comparingDouble(RowScore::score).reversed()
                    : Comparator.comparingDouble(RowScore::score));
            List<Map<String, Object>> out = new ArrayList<>();
            for (RowScore row : rows) {
                out.add(row.payload());
            }
            return out;
        }
    }

    private record RowScore(double score, Map<String, Object> payload) {
    }
}
