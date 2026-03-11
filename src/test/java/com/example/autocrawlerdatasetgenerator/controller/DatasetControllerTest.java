package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.DatasetExportService;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DatasetControllerTest {

    @Test
    void exportVersionShouldReturnAcceptedWhenJobIsPending() {
        CrawlMetadataService metadata = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        when(metadata.isEnabled()).thenReturn(true);
        when(exportService.requestExport("phones", 1, com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat.JSONL, false))
                .thenReturn(new DatasetExportJobResult(
                        "exp-1",
                        "phones",
                        1,
                        "jsonl",
                        "PENDING",
                        "2026-02-23T00:00:00Z",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ));

        DatasetController controller = new DatasetController(metadata, exportService);
        ResponseEntity<?> response = controller.exportVersion("phones", 1, "jsonl", false);

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
    }

    @Test
    void exportVersionShouldReturnBadRequestForInvalidFormat() {
        CrawlMetadataService metadata = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        when(metadata.isEnabled()).thenReturn(true);

        DatasetController controller = new DatasetController(metadata, exportService);
        ResponseEntity<?> response = controller.exportVersion("phones", 1, "xml", false);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void downloadManifestShouldReturnOkWhenSignatureIsValid() {
        CrawlMetadataService metadata = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        when(metadata.isEnabled()).thenReturn(true);
        when(exportService.openLocalFile("exp-1", "manifest", 1900000000L, "sig"))
                .thenReturn(Optional.of(new DatasetExportService.LocalExportFile(
                        new ByteArrayResource("{\"ok\":true}".getBytes()),
                        "application/json",
                        "dataset-card.json"
                )));

        DatasetController controller = new DatasetController(metadata, exportService);
        ResponseEntity<?> response = controller.downloadManifest("exp-1", 1900000000L, "sig");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getHeaders().getFirst("Content-Disposition"));
    }

    @Test
    void exportVersionShouldReturnNotFoundWhenDatasetVersionIsMissing() {
        CrawlMetadataService metadata = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        when(metadata.isEnabled()).thenReturn(true);
        when(exportService.requestExport("phones", 999, com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat.JSONL, false))
                .thenThrow(new IllegalArgumentException("Dataset version not found: phones v999"));

        DatasetController controller = new DatasetController(metadata, exportService);
        ResponseEntity<?> response = controller.exportVersion("phones", 999, "jsonl", false);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(response.getBody() instanceof Map<?, ?>);
    }
}
