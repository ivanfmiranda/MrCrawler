package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationProperties;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

@Service
public class NormalizationArtifactStoreService {
    private final NormalizationProperties properties;
    private final ObjectMapper mapper = new ObjectMapper();

    public NormalizationArtifactStoreService(NormalizationProperties properties) {
        this.properties = properties;
    }

    public StoredArtifact store(String normalizationRunId, NormalizationResult result) {
        if (result == null) {
            return StoredArtifact.none();
        }
        NormalizationProperties.ArtifactStore artifactStore = properties.getArtifactStore();
        if (artifactStore == null || !artifactStore.isEnabled()) {
            return StoredArtifact.none();
        }

        String runId = normalizeRunId(normalizationRunId);
        String extension = artifactStore.isCompress() ? ".json.gz" : ".json";
        Path baseDir = Path.of(defaultPath(artifactStore.getDir(), "normalization-artifacts"));
        Path runDir = baseDir.resolve(runId);
        Path artifact = runDir.resolve("normalization-result" + extension);

        try {
            Files.createDirectories(runDir);
            byte[] jsonBytes = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(toArtifactPayload(result));
            byte[] payload = artifactStore.isCompress() ? gzip(jsonBytes) : jsonBytes;
            Files.write(artifact, payload);
            return new StoredArtifact(
                    artifact.toString(),
                    sha256Hex(payload),
                    payload.length,
                    artifactStore.isCompress(),
                    Instant.now().toString()
            );
        } catch (Exception e) {
            return new StoredArtifact("", "", 0L, artifactStore.isCompress(), Instant.now().toString());
        }
    }

    private static Map<String, Object> toArtifactPayload(NormalizationResult result) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("profile", result.profile());
        out.put("extractorsApplied", result.extractorsApplied());
        out.put("duplicatesSkipped", result.duplicatesSkipped());
        out.put("rejectedByValidators", result.rejectedByValidators());
        out.put("validationsTotal", result.validationsTotal());
        out.put("averageConfidence", result.averageConfidence());
        out.put("extractorEntityCounts", result.extractorEntityCounts());
        out.put("manifest", result.manifest());
        out.put("report", result.report());
        out.put("notes", result.notes());

        List<Map<String, Object>> entities = new ArrayList<>();
        result.entities().forEach(entity -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", entity.id());
            row.put("type", entity.type());
            row.put("provenance", Map.of(
                    "runId", entity.provenance().runId(),
                    "url", entity.provenance().url(),
                    "chunkId", entity.provenance().chunkId(),
                    "extractorId", entity.provenance().extractorId()
            ));
            row.put("attributes", entity.attributes().asMap());
            row.put("attributeConfidence", entity.attributeConfidence());
            row.put("confidence", entity.confidence());
            entities.add(row);
        });
        out.put("entities", entities);

        List<Map<String, Object>> relations = new ArrayList<>();
        result.relations().forEach(relation -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("fromEntityId", relation.fromEntityId());
            row.put("toEntityId", relation.toEntityId());
            row.put("type", relation.type());
            row.put("attributes", relation.attributes().asMap());
            row.put("confidence", relation.confidence());
            relations.add(row);
        });
        out.put("relations", relations);
        out.put("merges", result.merges());
        return out;
    }

    private static byte[] gzip(byte[] input) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
            gzip.write(input == null ? new byte[0] : input);
        }
        return baos.toByteArray();
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes == null ? new byte[0] : bytes);
            StringBuilder out = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (Exception e) {
            return UUID.nameUUIDFromBytes(bytes == null ? new byte[0] : bytes).toString();
        }
    }

    private static String normalizeRunId(String runId) {
        if (runId == null || runId.isBlank()) {
            return UUID.randomUUID().toString();
        }
        return runId.trim();
    }

    private static String defaultPath(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }

    public record StoredArtifact(
            String path,
            String sha256,
            long sizeBytes,
            boolean compressed,
            String storedAt
    ) {
        public static StoredArtifact none() {
            return new StoredArtifact("", "", 0L, false, "");
        }

        public boolean present() {
            return path != null && !path.isBlank();
        }
    }
}
