package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationProperties;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationRunManifest;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalizationArtifactStoreServiceTest {

    @Test
    void shouldStoreArtifactOnFilesystem() throws Exception {
        Path tempDir = Files.createTempDirectory("norm-artifacts-test");
        NormalizationProperties properties = new NormalizationProperties();
        properties.getArtifactStore().setEnabled(true);
        properties.getArtifactStore().setCompress(true);
        properties.getArtifactStore().setDir(tempDir.toString());

        NormalizationArtifactStoreService service = new NormalizationArtifactStoreService(properties);
        NormalizationArtifactStoreService.StoredArtifact artifact = service.store("run-123", sampleResult());

        assertTrue(artifact.present());
        assertFalse(artifact.sha256().isBlank());
        assertTrue(Files.exists(Path.of(artifact.path())));
    }

    private static NormalizationResult sampleResult() {
        Entity part = Entity.of("part", "https://example.com/p", "regex");
        part.attributes().put("code", "ABC");
        part.setConfidence(0.8d);
        return new NormalizationResult(
                "autoparts",
                List.of("regex"),
                List.of(part),
                List.of(),
                List.of(),
                0,
                0,
                0,
                0.8d,
                Map.of("regex", 1L),
                new NormalizationRunManifest("autoparts", List.of("regex"), "dev", "fp", "run", "a", "b", 1, 0, 0),
                new NormalizationReport(Map.of(), Map.of(), 0d, Map.of(), List.of(), List.of()),
                List.of()
        );
    }
}
