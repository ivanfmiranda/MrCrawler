package tools.dataset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class DatasetQualityGate {
    private final Config config;

    public DatasetQualityGate(Config config) {
        this.config = config == null ? Config.defaults() : config;
    }

    public Result evaluate(Metrics metrics) {
        return evaluate(metrics, null);
    }

    public Result evaluate(Metrics metrics, GoldenMetrics goldenMetrics) {
        Metrics safe = metrics == null ? new Metrics(0L, 0L, 0L, 0d, 0L) : metrics;
        List<String> failures = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        double noiseRate = safe.totalRows() == 0 ? 0d : safe.noiseRows() / (double) safe.totalRows();
        double placeholderRate = safe.totalRows() == 0 ? 0d : safe.placeholderRows() / (double) safe.totalRows();
        double averageScore = safe.averageScore();
        double completeDimensionsRate = safe.productRows() == 0
                ? 0d
                : safe.productRowsWithCompleteDimensions() / (double) safe.productRows();
        double usefulCodeRate = safe.productRows() == 0
                ? 0d
                : safe.productRowsWithUsefulCodes() / (double) safe.productRows();
        double estimatedDimensionsRate = safe.productRows() == 0
                ? 0d
                : safe.productRowsWithEstimatedDimensions() / (double) safe.productRows();

        if (noiseRate > config.maxNoiseRate()) {
            failures.add("noise_rate");
        }
        if (averageScore < config.minAverageScore()) {
            failures.add("average_score");
        }
        if (placeholderRate > config.maxPlaceholderRate()) {
            failures.add("placeholder_rate");
        }

        if (safe.uniqueUrls() < config.minUniqueUrls()) {
            if (config.failOnLowUniqueUrls()) {
                failures.add("unique_urls");
            } else {
                warnings.add("unique_urls");
            }
        }

        boolean marketplaceMlTarget = safe.targets() != null && safe.targets().contains(DatasetTarget.MARKETPLACE_ML);
        if (marketplaceMlTarget) {
            if (completeDimensionsRate < config.minMarketplaceMlCompleteDimensionsRate()) {
                failures.add("ml_dimensions_complete_rate");
            }
            if (usefulCodeRate < config.minMarketplaceMlUsefulCodeRate()) {
                failures.add("ml_useful_code_rate");
            }
            if (config.warnOnMarketplaceMlEstimatedDimensions() && estimatedDimensionsRate > 0d) {
                warnings.add("ml_dimensions_estimated");
            }
        }

        boolean goldenEnabled = goldenMetrics != null;
        if (goldenEnabled) {
            if (config.minGoldenF1Brand() != null
                    && goldenMetrics.f1Brand() < config.minGoldenF1Brand()) {
                failures.add("golden_f1_brand");
            }
            if (config.maxGoldenFalsePositiveRateBrand() != null
                    && goldenMetrics.falsePositiveRateBrand() > config.maxGoldenFalsePositiveRateBrand()) {
                failures.add("golden_fpr_brand");
            }
            if (config.minGoldenAccuracyContentType() != null
                    && goldenMetrics.accuracyContentType() < config.minGoldenAccuracyContentType()) {
                failures.add("golden_accuracy_content_type");
            }
            if (config.minGoldenCoverage() != null
                    && goldenMetrics.coverage() < config.minGoldenCoverage()) {
                failures.add("golden_coverage");
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalRows", safe.totalRows());
        stats.put("noiseRows", safe.noiseRows());
        stats.put("noiseRate", noiseRate);
        stats.put("placeholderRows", safe.placeholderRows());
        stats.put("placeholderRate", placeholderRate);
        stats.put("averageScore", averageScore);
        stats.put("uniqueUrls", safe.uniqueUrls());
        stats.put("productRows", safe.productRows());
        stats.put("productRowsWithCompleteDimensions", safe.productRowsWithCompleteDimensions());
        stats.put("productRowsWithUsefulCodes", safe.productRowsWithUsefulCodes());
        stats.put("productRowsWithEstimatedDimensions", safe.productRowsWithEstimatedDimensions());
        stats.put("completeDimensionsRate", completeDimensionsRate);
        stats.put("usefulCodeRate", usefulCodeRate);
        stats.put("estimatedDimensionsRate", estimatedDimensionsRate);
        stats.put("targets", safe.targets() == null ? List.of() : safe.targets().stream().map(DatasetTarget::token).toList());
        Map<String, Object> thresholds = new LinkedHashMap<>();
        thresholds.put("maxNoiseRate", config.maxNoiseRate());
        thresholds.put("minAverageScore", config.minAverageScore());
        thresholds.put("maxPlaceholderRate", config.maxPlaceholderRate());
        thresholds.put("minUniqueUrls", config.minUniqueUrls());
        thresholds.put("failOnLowUniqueUrls", config.failOnLowUniqueUrls());
        thresholds.put("minMarketplaceMlCompleteDimensionsRate", config.minMarketplaceMlCompleteDimensionsRate());
        thresholds.put("minMarketplaceMlUsefulCodeRate", config.minMarketplaceMlUsefulCodeRate());
        thresholds.put("warnOnMarketplaceMlEstimatedDimensions", config.warnOnMarketplaceMlEstimatedDimensions());
        thresholds.put("minGoldenF1Brand", config.minGoldenF1Brand());
        thresholds.put("maxGoldenFalsePositiveRateBrand", config.maxGoldenFalsePositiveRateBrand());
        thresholds.put("minGoldenAccuracyContentType", config.minGoldenAccuracyContentType());
        thresholds.put("minGoldenCoverage", config.minGoldenCoverage());
        stats.put("thresholds", thresholds);
        stats.put("goldenEvaluationEnabled", goldenEnabled);
        if (goldenEnabled) {
            stats.put("goldenMetrics", Map.of(
                    "f1Brand", goldenMetrics.f1Brand(),
                    "falsePositiveRateBrand", goldenMetrics.falsePositiveRateBrand(),
                    "accuracyContentType", goldenMetrics.accuracyContentType(),
                    "coverage", goldenMetrics.coverage()
            ));
        }
        return new Result(failures.isEmpty(), failures, warnings, stats);
    }

    public Config config() {
        return config;
    }

    public record Config(
            double maxNoiseRate,
            double minAverageScore,
            double maxPlaceholderRate,
            long minUniqueUrls,
            boolean failOnLowUniqueUrls,
            Double minGoldenF1Brand,
            Double maxGoldenFalsePositiveRateBrand,
            Double minGoldenAccuracyContentType,
            Double minGoldenCoverage,
            double minMarketplaceMlCompleteDimensionsRate,
            double minMarketplaceMlUsefulCodeRate,
            boolean warnOnMarketplaceMlEstimatedDimensions
    ) {
        public Config(
                double maxNoiseRate,
                double minAverageScore,
                double maxPlaceholderRate,
                long minUniqueUrls,
                boolean failOnLowUniqueUrls
        ) {
            this(
                    maxNoiseRate,
                    minAverageScore,
                    maxPlaceholderRate,
                    minUniqueUrls,
                    failOnLowUniqueUrls,
                    null,
                    null,
                    null,
                    null,
                    1.0d,
                    0.0d,
                    true
            );
        }

        public Config(
                double maxNoiseRate,
                double minAverageScore,
                double maxPlaceholderRate,
                long minUniqueUrls,
                boolean failOnLowUniqueUrls,
                Double minGoldenF1Brand,
                Double maxGoldenFalsePositiveRateBrand,
                Double minGoldenAccuracyContentType,
                Double minGoldenCoverage
        ) {
            this(
                    maxNoiseRate,
                    minAverageScore,
                    maxPlaceholderRate,
                    minUniqueUrls,
                    failOnLowUniqueUrls,
                    minGoldenF1Brand,
                    maxGoldenFalsePositiveRateBrand,
                    minGoldenAccuracyContentType,
                    minGoldenCoverage,
                    1.0d,
                    0.0d,
                    true
            );
        }

        public Config {
            minGoldenF1Brand = sanitizeThreshold(minGoldenF1Brand);
            maxGoldenFalsePositiveRateBrand = sanitizeThreshold(maxGoldenFalsePositiveRateBrand);
            minGoldenAccuracyContentType = sanitizeThreshold(minGoldenAccuracyContentType);
            minGoldenCoverage = sanitizeThreshold(minGoldenCoverage);
            minMarketplaceMlCompleteDimensionsRate = sanitizePrimitiveThreshold(minMarketplaceMlCompleteDimensionsRate, 1.0d);
            minMarketplaceMlUsefulCodeRate = sanitizePrimitiveThreshold(minMarketplaceMlUsefulCodeRate, 0.0d);
        }

        public static Config defaults() {
            return new Config(0.20d, 0.35d, 0.05d, 1L, false, 0.70d, 0.35d, 0.85d, 0.90d, 1.0d, 0.0d, true);
        }

        private static Double sanitizeThreshold(Double value) {
            if (value == null || Double.isNaN(value) || Double.isInfinite(value)) {
                return null;
            }
            if (value < 0d) {
                return 0d;
            }
            if (value > 1d) {
                return 1d;
            }
            return value;
        }

        private static double sanitizePrimitiveThreshold(double value, double fallback) {
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return fallback;
            }
            if (value < 0d) {
                return 0d;
            }
            if (value > 1d) {
                return 1d;
            }
            return value;
        }
    }

    public record Metrics(
            long totalRows,
            long noiseRows,
            long placeholderRows,
            double averageScore,
            long uniqueUrls,
            long productRows,
            long productRowsWithCompleteDimensions,
            long productRowsWithUsefulCodes,
            long productRowsWithEstimatedDimensions,
            Set<DatasetTarget> targets
    ) {
        public Metrics(
                long totalRows,
                long noiseRows,
                long placeholderRows,
                double averageScore,
                long uniqueUrls
        ) {
            this(
                    totalRows,
                    noiseRows,
                    placeholderRows,
                    averageScore,
                    uniqueUrls,
                    0L,
                    0L,
                    0L,
                    0L,
                    Set.of(DatasetTarget.GENERIC_CATALOG)
            );
        }
    }

    public record GoldenMetrics(
            double f1Brand,
            double falsePositiveRateBrand,
            double accuracyContentType,
            double coverage
    ) {
    }

    public record Result(
            boolean passed,
            List<String> failures,
            List<String> warnings,
            Map<String, Object> metrics
    ) {
    }
}
