package tools.dataset.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

public final class GoldenEvaluationReportWriter {
    private final ObjectMapper mapper;

    public GoldenEvaluationReportWriter() {
        this(new ObjectMapper());
    }

    public GoldenEvaluationReportWriter(ObjectMapper mapper) {
        this.mapper = mapper == null ? new ObjectMapper() : mapper;
    }

    public Path write(
            Path outDir,
            int datasetVersion,
            String pipelineConfigHash,
            Path datasetPath,
            Path goldenPath,
            ExtractionEvaluator.EvaluationSummary summary
    ) throws Exception {
        if (outDir == null) {
            throw new IllegalArgumentException("Output directory is required.");
        }
        if (summary == null) {
            throw new IllegalArgumentException("Evaluation summary is required.");
        }
        Files.createDirectories(outDir);
        String fileName = "golden-evaluation-v" + datasetVersion + ".json";
        Path output = outDir.resolve(fileName);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("datasetVersion", datasetVersion);
        payload.put("evaluatedExamples", summary.matchedExamples());
        payload.put("goldenExamples", summary.goldenExamples());
        payload.put("missingExamples", summary.missingExamples());
        payload.put("missingIds", summary.missingIds());
        payload.put("metrics", summary.metrics().toMap());
        payload.put("counters", summary.counters());
        payload.put("timestamp", Instant.now().toString());
        payload.put("pipelineConfigHash", pipelineConfigHash == null ? "" : pipelineConfigHash);
        payload.put("datasetPath", datasetPath == null ? "" : datasetPath.toString());
        payload.put("goldenPath", goldenPath == null ? "" : goldenPath.toString());

        Files.write(output, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(payload));
        return output;
    }
}
