package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.DatasetChunkExportRow;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DatasetExportServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldGenerateJsonlAndManifestWithSignedLocalUrls() throws Exception {
        String datasetName = "phones";
        int version = 3;
        List<DatasetChunkExportRow> rows = sampleRows(datasetName, version);

        CrawlMetadataService metadata = mockMetadata(datasetName, version, rows);
        DatasetExportService service = new DatasetExportService(
                metadata,
                1,
                tempDir.resolve("exports").toString(),
                600,
                "unit-test-secret",
                false,
                "",
                "us-east-1",
                "",
                "",
                "",
                true
        );

        try {
            DatasetExportJobResult requested = service.requestExport(datasetName, version, DatasetExportFormat.JSONL, false);
            DatasetExportJobResult completed = waitTerminal(service, requested.exportId());

            assertEquals("COMPLETED", completed.status(), "Parquet export error: " + completed.error());
            assertNotNull(completed.downloadUrl());
            assertNotNull(completed.manifestUrl());
            assertNotNull(completed.checksumSha256());
            assertTrue(completed.fileSizeBytes() != null && completed.fileSizeBytes() > 0L);

            Map<String, String> downloadQuery = parseSignedQuery(completed.downloadUrl());
            var localExport = service.openLocalFile(
                    completed.exportId(),
                    "download",
                    Long.parseLong(downloadQuery.get("expires")),
                    downloadQuery.get("sig")
            );
            assertTrue(localExport.isPresent());
            String jsonl = new String(
                    localExport.orElseThrow().resource().getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8
            );
            assertTrue(jsonl.contains("\"datasetName\":\"phones\""));
            assertTrue(jsonl.contains("\"chunk\":\"Amortecedor BOSCH 0986AF1234 Medidas 20 x 10 x 5 cm Peso 1,2 kg\""));
            assertTrue(jsonl.contains("\"codes\""));
            assertTrue(jsonl.contains("\"dimensions\""));

            Map<String, String> manifestQuery = parseSignedQuery(completed.manifestUrl());
            var manifest = service.openLocalFile(
                    completed.exportId(),
                    "manifest",
                    Long.parseLong(manifestQuery.get("expires")),
                    manifestQuery.get("sig")
            );
            assertTrue(manifest.isPresent());
            String manifestJson = new String(
                    manifest.orElseThrow().resource().getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8
            );
            assertTrue(manifestJson.contains("\"schemaVersion\""));
            assertTrue(manifestJson.contains("\"datasetName\" : \"phones\""));
        } finally {
            service.shutdown();
        }
    }

    @Test
    void shouldReuseJobWhenForceIsFalseAndCreateNewWhenForceIsTrue() throws Exception {
        String datasetName = "phones";
        int version = 1;
        CrawlMetadataService metadata = mockMetadata(datasetName, version, sampleRows(datasetName, version));
        DatasetExportService service = new DatasetExportService(
                metadata,
                1,
                tempDir.resolve("exports").toString(),
                600,
                "unit-test-secret",
                false,
                "",
                "us-east-1",
                "",
                "",
                "",
                true
        );
        try {
            DatasetExportJobResult first = service.requestExport(datasetName, version, DatasetExportFormat.JSONL, false);
            DatasetExportJobResult reused = service.requestExport(datasetName, version, DatasetExportFormat.JSONL, false);
            assertEquals(first.exportId(), reused.exportId());

            DatasetExportJobResult forced = service.requestExport(datasetName, version, DatasetExportFormat.JSONL, true);
            assertFalse(first.exportId().equals(forced.exportId()));

            assertEquals("COMPLETED", waitTerminal(service, first.exportId()).status());
            assertEquals("COMPLETED", waitTerminal(service, forced.exportId()).status());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void shouldGenerateParquetFileWithParquetMagicHeader() throws Exception {
        String datasetName = "phones";
        int version = 2;
        CrawlMetadataService metadata = mockMetadata(datasetName, version, sampleRows(datasetName, version));
        DatasetExportService service = new DatasetExportService(
                metadata,
                1,
                tempDir.resolve("exports").toString(),
                600,
                "unit-test-secret",
                false,
                "",
                "us-east-1",
                "",
                "",
                "",
                true
        );
        try {
            DatasetExportJobResult requested = service.requestExport(datasetName, version, DatasetExportFormat.PARQUET, false);
            DatasetExportJobResult completed = waitTerminal(service, requested.exportId());

            if (!"COMPLETED".equals(completed.status())) {
                fail("Parquet export failed: " + completed.error());
            }
            assertEquals("COMPLETED", completed.status());
            Map<String, String> query = parseSignedQuery(completed.downloadUrl());
            var localParquet = service.openLocalFile(
                    completed.exportId(),
                    "download",
                    Long.parseLong(query.get("expires")),
                    query.get("sig")
            );
            assertTrue(localParquet.isPresent());
            byte[] parquetBytes = localParquet.orElseThrow().resource().getInputStream().readNBytes(4);
            assertArrayEquals("PAR1".getBytes(StandardCharsets.UTF_8), parquetBytes);
        } finally {
            service.shutdown();
        }
    }

    private static DatasetExportJobResult waitTerminal(DatasetExportService service, String exportId) throws Exception {
        long deadline = System.currentTimeMillis() + 10000L;
        while (System.currentTimeMillis() < deadline) {
            DatasetExportJobResult current = service.getExportJob(exportId).orElseThrow();
            if (!"PENDING".equalsIgnoreCase(current.status()) && !"RUNNING".equalsIgnoreCase(current.status())) {
                return current;
            }
            Thread.sleep(50L);
        }
        fail("Timed out waiting export job: " + exportId);
        return null;
    }

    private static CrawlMetadataService mockMetadata(
            String datasetName,
            int version,
            List<DatasetChunkExportRow> rows
    ) {
        CrawlMetadataService metadata = mock(CrawlMetadataService.class);
        when(metadata.isEnabled()).thenReturn(true);
        when(metadata.datasetVersionExists(datasetName, version)).thenReturn(true);
        when(metadata.listDatasetChunkRows(datasetName, version)).thenReturn(rows);
        when(metadata.listDatasets()).thenReturn(List.of(
                new DatasetSummary(
                        datasetName,
                        "Smartphone dataset",
                        "example.com",
                        "data-team",
                        "daily",
                        "private",
                        "internal",
                        "https://example.com/terms",
                        "Source: example.com",
                        "2026-02-23T00:00:00Z",
                        version,
                        version,
                        0.91d,
                        "2026-02-23T00:00:00Z"
                )
        ));
        when(metadata.listDatasetVersions(datasetName)).thenReturn(List.of(
                new DatasetVersionSummary(
                        datasetName,
                        version,
                        "run-123",
                        "COMPLETED",
                        "datasets/phones.jsonl",
                        10,
                        rows.size(),
                        0.91d,
                        "PUBLISHED",
                        "OK",
                        "2026-02-23T00:00:00Z",
                        "2026-02-23T00:00:00Z",
                        "2026-02-23T00:00:30Z",
                        "2026-02-23T00:00:30Z",
                        "PIPELINE_SYNC",
                        "datasets/phones-v0001.manifest.json"
                )
        ));
        return metadata;
    }

    private static List<DatasetChunkExportRow> sampleRows(String datasetName, int version) {
        return List.of(
                new DatasetChunkExportRow(
                        datasetName,
                        version,
                        "run-123",
                        "chunk-1",
                        "https://example.com/p/1",
                        "Phone A",
                        "Amortecedor BOSCH 0986AF1234 Medidas 20 x 10 x 5 cm Peso 1,2 kg",
                        "[\"snapdragon\"]",
                        "sha-1",
                        "2026-02-23T00:00:00Z"
                ),
                new DatasetChunkExportRow(
                        datasetName,
                        version,
                        "run-123",
                        "chunk-2",
                        "https://example.com/p/2",
                        "Phone B",
                        "Battery 5000 mAh",
                        "[\"battery\"]",
                        "sha-2",
                        "2026-02-23T00:00:01Z"
                )
        );
    }

    private static Map<String, String> parseSignedQuery(String pathAndQuery) {
        URI uri = URI.create("http://localhost" + pathAndQuery);
        String rawQuery = uri.getRawQuery();
        Map<String, String> out = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return out;
        }
        String[] pairs = rawQuery.split("&");
        for (String pair : pairs) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                out.put(parts[0], parts[1]);
            }
        }
        return out;
    }
}
