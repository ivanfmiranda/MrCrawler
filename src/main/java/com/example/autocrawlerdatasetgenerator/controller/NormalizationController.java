package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.NormalizationPreviewRequest;
import com.example.autocrawlerdatasetgenerator.model.RunChunkSample;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationEngine;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationProperties;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationRunExecution;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.NormalizationRunService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class NormalizationController {
    private static final Logger log = LoggerFactory.getLogger(NormalizationController.class);
    private final NormalizationEngine normalizationEngine;
    private final NormalizationRunService normalizationRunService;
    private final NormalizationProperties normalizationProperties;
    private final CrawlMetadataService metadataService;

    public NormalizationController(
            NormalizationEngine normalizationEngine,
            NormalizationRunService normalizationRunService,
            NormalizationProperties normalizationProperties,
            CrawlMetadataService metadataService
    ) {
        this.normalizationEngine = normalizationEngine;
        this.normalizationRunService = normalizationRunService;
        this.normalizationProperties = normalizationProperties;
        this.metadataService = metadataService;
    }

    @PostMapping("/normalization/preview")
    public ResponseEntity<NormalizationResult> preview(@RequestBody NormalizationPreviewRequest request) {
        String profile = request.getProfile() == null || request.getProfile().isBlank()
                ? normalizationProperties.getProfile()
                : request.getProfile();
        List<String> extractors = request.getExtractors() == null || request.getExtractors().isEmpty()
                ? normalizationProperties.getExtractors()
                : request.getExtractors();
        List<NormalizationInput> inputs = resolveInputs(request);
        return ResponseEntity.ok(normalizationEngine.normalize(profile, extractors, inputs));
    }

    @PostMapping("/normalization/run")
    public ResponseEntity<NormalizationRunExecution> run(@RequestBody NormalizationPreviewRequest request) {
        String profile = request.getProfile() == null || request.getProfile().isBlank()
                ? normalizationProperties.getProfile()
                : request.getProfile();
        List<String> extractors = request.getExtractors() == null || request.getExtractors().isEmpty()
                ? normalizationProperties.getExtractors()
                : request.getExtractors();
        List<NormalizationInput> inputs = resolveInputs(request);
        return ResponseEntity.ok(normalizationRunService.execute(
                safe(request.getRunId()),
                profile,
                extractors,
                inputs,
                request.isPersist()
        ));
    }

    @GetMapping("/normalization/config")
    public ResponseEntity<Map<String, Object>> config() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", normalizationProperties.isEnabled());
        out.put("persistRuns", normalizationProperties.isPersistRuns());
        out.put("profile", normalizationProperties.getProfile());
        out.put("extractors", normalizationProperties.getExtractors());
        out.put("dedupeScope", normalizationProperties.getDedupeScope());
        out.put("codeVersion", normalizationProperties.getCodeVersion());
        Map<String, Object> llm = new LinkedHashMap<>();
        llm.put("enabled", normalizationProperties.getLlm().isEnabled());
        llm.put("timeoutMs", normalizationProperties.getLlm().getTimeoutMs());
        llm.put("maxCallsPerMinute", normalizationProperties.getLlm().getMaxCallsPerMinute());
        llm.put("budgetPerMinute", normalizationProperties.getLlm().getBudgetPerMinute());
        out.put("llm", llm);
        Map<String, Object> artifactStore = new LinkedHashMap<>();
        artifactStore.put("enabled", normalizationProperties.getArtifactStore().isEnabled());
        artifactStore.put("dir", normalizationProperties.getArtifactStore().getDir());
        artifactStore.put("compress", normalizationProperties.getArtifactStore().isCompress());
        out.put("artifactStore", artifactStore);
        Map<String, Object> qualityGate = new LinkedHashMap<>();
        qualityGate.put("enabled", normalizationProperties.getQualityGate().isEnabled());
        qualityGate.put("minEntities", normalizationProperties.getQualityGate().getMinEntities());
        qualityGate.put("minAverageConfidence", normalizationProperties.getQualityGate().getMinAverageConfidence());
        qualityGate.put("maxRejectedRate", normalizationProperties.getQualityGate().getMaxRejectedRate());
        qualityGate.put("maxDuplicateRate", normalizationProperties.getQualityGate().getMaxDuplicateRate());
        qualityGate.put("requiredEntityTypes", normalizationProperties.getQualityGate().getRequiredEntityTypes());
        out.put("qualityGate", qualityGate);
        out.put("availableProfiles", normalizationEngine.availableProfiles());
        return ResponseEntity.ok(out);
    }

    private List<NormalizationInput> resolveInputs(NormalizationPreviewRequest request) {
        if (request == null) {
            log.info("normalization_input_build source=api mode=request payload=missing inputsTotal=0");
            return List.of();
        }
        String html = safe(request.getHtml());
        String text = safe(request.getText());
        if (!html.isBlank() || !text.isBlank()) {
            log.info(
                    "normalization_input_build source=api mode=direct profile={} extractors={} inputsTotal=1 hasHtml={} hasText={}",
                    safe(request.getProfile()),
                    request.getExtractors() == null ? List.of() : request.getExtractors(),
                    !html.isBlank(),
                    !text.isBlank()
            );
            return List.of(new NormalizationInput(
                    "",
                    "",
                    safe(request.getUrl()),
                    safe(request.getTitle()),
                    safeDefault(request.getContentType(), "text/html"),
                    html,
                    text
            ));
        }

        String runId = safe(request.getRunId());
        if (runId.isBlank()) {
            log.info(
                    "normalization_input_build source=api mode=run-chunks runId=missing requestedSample={} inputsTotal=0",
                    Math.max(1, Math.min(200, request.getSample()))
            );
            return List.of();
        }
        int sample = Math.max(1, Math.min(200, request.getSample()));
        List<RunChunkSample> chunks = metadataService.listRunChunks(runId, sample);
        if (chunks == null || chunks.isEmpty()) {
            log.info(
                    "normalization_input_build source=api mode=run-chunks runId={} requestedSample={} chunksFetched=0 inputsTotal=0",
                    runId,
                    sample
            );
            return List.of();
        }
        List<NormalizationInput> out = new java.util.ArrayList<>();
        int index = 1;
        int emptyChunkText = 0;
        for (RunChunkSample chunk : chunks) {
            String chunkText = safe(chunk.chunkText());
            if (chunkText.isBlank()) {
                emptyChunkText++;
            }
            out.add(new NormalizationInput(
                    runId,
                    "chunk-" + index++,
                    safe(chunk.url()),
                    safe(chunk.title()),
                    "text/plain",
                    "",
                    chunkText
            ));
        }
        log.info(
                "normalization_input_build source=api mode=run-chunks runId={} requestedSample={} chunksFetched={} inputsTotal={} emptyChunkText={}",
                runId,
                sample,
                chunks.size(),
                out.size(),
                emptyChunkText
        );
        return out;
    }

    private static String safe(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    private static String safeDefault(String value, String fallback) {
        String normalized = safe(value);
        return normalized.isBlank() ? fallback : normalized;
    }
}
