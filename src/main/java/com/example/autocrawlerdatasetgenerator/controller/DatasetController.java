package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.DatasetChangeSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetChunkSearchHit;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetPageSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import com.example.autocrawlerdatasetgenerator.service.AccessControlInterceptor;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.DatasetExportService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
public class DatasetController {
    private final CrawlMetadataService metadataService;
    private final DatasetExportService exportService;

    public DatasetController(CrawlMetadataService metadataService, DatasetExportService exportService) {
        this.metadataService = metadataService;
        this.exportService = exportService;
    }

    @GetMapping("/datasets")
    public ResponseEntity<List<DatasetSummary>> listDatasets() {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(List.of());
        }
        return ResponseEntity.ok(metadataService.listDatasets());
    }

    @GetMapping("/datasets/{name}/versions")
    public ResponseEntity<List<DatasetVersionSummary>> listDatasetVersions(@PathVariable("name") String datasetName) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(List.of());
        }
        return ResponseEntity.ok(metadataService.listDatasetVersions(datasetName));
    }

    @GetMapping("/datasets/{name}/versions/{version}/search")
    public ResponseEntity<List<DatasetChunkSearchHit>> searchVersion(
            HttpServletRequest request,
            @PathVariable("name") String datasetName,
            @PathVariable("version") int version,
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "limit", defaultValue = "20") int limit,
            @RequestParam(value = "offset", defaultValue = "0") int offset
    ) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(List.of());
        }
        int boundedLimit = applyResultLimit(request, limit, 200);
        return ResponseEntity.ok(metadataService.searchDatasetChunks(datasetName, version, query, boundedLimit, offset));
    }

    @GetMapping("/datasets/{name}/versions/{version}/pages")
    public ResponseEntity<List<DatasetPageSummary>> listVersionPages(
            HttpServletRequest request,
            @PathVariable("name") String datasetName,
            @PathVariable("version") int version,
            @RequestParam(value = "urlContains", defaultValue = "") String urlContains,
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "limit", defaultValue = "20") int limit,
            @RequestParam(value = "offset", defaultValue = "0") int offset
    ) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(List.of());
        }
        int boundedLimit = applyResultLimit(request, limit, 200);
        return ResponseEntity.ok(metadataService.listDatasetPages(datasetName, version, urlContains, query, boundedLimit, offset));
    }

    @GetMapping("/datasets/{name}/latest/search")
    public ResponseEntity<List<DatasetChunkSearchHit>> searchLatest(
            HttpServletRequest request,
            @PathVariable("name") String datasetName,
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "limit", defaultValue = "20") int limit,
            @RequestParam(value = "offset", defaultValue = "0") int offset
    ) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(List.of());
        }
        Optional<Integer> latest = metadataService.latestPublishedDatasetVersion(datasetName);
        if (latest.isEmpty()) {
            latest = metadataService.latestDatasetVersion(datasetName);
        }
        if (latest.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        int boundedLimit = applyResultLimit(request, limit, 200);
        return ResponseEntity.ok(metadataService.searchDatasetChunks(datasetName, latest.get(), query, boundedLimit, offset));
    }

    @GetMapping("/datasets/{name}/latest/pages")
    public ResponseEntity<List<DatasetPageSummary>> listLatestPages(
            HttpServletRequest request,
            @PathVariable("name") String datasetName,
            @RequestParam(value = "urlContains", defaultValue = "") String urlContains,
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "limit", defaultValue = "20") int limit,
            @RequestParam(value = "offset", defaultValue = "0") int offset
    ) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(List.of());
        }
        Optional<Integer> latest = metadataService.latestPublishedDatasetVersion(datasetName);
        if (latest.isEmpty()) {
            latest = metadataService.latestDatasetVersion(datasetName);
        }
        if (latest.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        int boundedLimit = applyResultLimit(request, limit, 200);
        return ResponseEntity.ok(metadataService.listDatasetPages(datasetName, latest.get(), urlContains, query, boundedLimit, offset));
    }

    @GetMapping("/datasets/{name}/changes")
    public ResponseEntity<DatasetChangeSummary> datasetChanges(
            HttpServletRequest request,
            @PathVariable("name") String datasetName,
            @RequestParam(value = "from", required = false) Integer fromVersion,
            @RequestParam(value = "to", required = false) Integer toVersion,
            @RequestParam(value = "sampleLimit", defaultValue = "20") int sampleLimit,
            @RequestParam(value = "publishedOnly", defaultValue = "true") boolean publishedOnly
    ) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }

        Optional<Integer> resolvedTo = resolveToVersion(datasetName, toVersion, publishedOnly);
        if (resolvedTo.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Optional<Integer> resolvedFrom = resolveFromVersion(datasetName, fromVersion, resolvedTo.get(), publishedOnly);
        if (resolvedFrom.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        int boundedLimit = applyResultLimit(request, sampleLimit, 200);
        return metadataService.computeDatasetChanges(datasetName, resolvedFrom.get(), resolvedTo.get(), boundedLimit)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/datasets/{name}/versions/{version}/export")
    public ResponseEntity<?> exportVersion(
            @PathVariable("name") String datasetName,
            @PathVariable("version") int version,
            @RequestParam(value = "format", defaultValue = "jsonl") String format,
            @RequestParam(value = "force", defaultValue = "false") boolean force
    ) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled. Enable metadata to use exports."));
        }

        DatasetExportFormat resolvedFormat;
        try {
            resolvedFormat = DatasetExportFormat.fromString(format);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid export format.")));
        }

        try {
            DatasetExportJobResult result = exportService.requestExport(datasetName, version, resolvedFormat, force);
            HttpStatus status = "COMPLETED".equalsIgnoreCase(result.status())
                    ? HttpStatus.OK
                    : HttpStatus.ACCEPTED;
            return ResponseEntity.status(status).body(result);
        } catch (IllegalArgumentException e) {
            String error = safeError(e, "Invalid export request.");
            if (error.toLowerCase().contains("not found")) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", error));
            }
            return ResponseEntity.badRequest().body(Map.of("error", error));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Export service unavailable.")));
        }
    }

    @GetMapping("/exports/{exportId}")
    public ResponseEntity<DatasetExportJobResult> exportStatus(@PathVariable("exportId") String exportId) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return exportService.getExportJob(exportId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/exports/{exportId}/download")
    public ResponseEntity<Resource> downloadExport(
            @PathVariable("exportId") String exportId,
            @RequestParam("expires") long expiresEpochSeconds,
            @RequestParam("sig") String signature
    ) {
        return streamLocalExportFile(exportId, "download", expiresEpochSeconds, signature);
    }

    @GetMapping("/exports/{exportId}/manifest")
    public ResponseEntity<Resource> downloadManifest(
            @PathVariable("exportId") String exportId,
            @RequestParam("expires") long expiresEpochSeconds,
            @RequestParam("sig") String signature
    ) {
        return streamLocalExportFile(exportId, "manifest", expiresEpochSeconds, signature);
    }

    private ResponseEntity<Resource> streamLocalExportFile(
            String exportId,
            String type,
            long expiresEpochSeconds,
            String signature
    ) {
        if (!metadataService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return exportService.openLocalFile(exportId, type, expiresEpochSeconds, signature)
                .map(file -> {
                    MediaType mediaType;
                    try {
                        mediaType = MediaType.parseMediaType(file.contentType());
                    } catch (Exception ignored) {
                        mediaType = MediaType.APPLICATION_OCTET_STREAM;
                    }
                    return ResponseEntity.ok()
                            .contentType(mediaType)
                            .header("Cache-Control", "no-store")
                            .header("Content-Disposition", "attachment; filename=\"" + file.fileName() + "\"")
                            .body(file.resource());
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
    }

    private Optional<Integer> resolveToVersion(String datasetName, Integer toVersion, boolean publishedOnly) {
        if (toVersion != null && toVersion > 0) {
            return Optional.of(toVersion);
        }
        if (publishedOnly) {
            Optional<Integer> published = metadataService.latestPublishedDatasetVersion(datasetName);
            if (published.isPresent()) {
                return published;
            }
        }
        return metadataService.latestDatasetVersion(datasetName);
    }

    private static String safeError(Exception e, String fallback) {
        if (e == null || e.getMessage() == null || e.getMessage().isBlank()) {
            return fallback;
        }
        return e.getMessage();
    }

    private static int applyResultLimit(HttpServletRequest request, int requested, int absoluteMax) {
        int normalizedRequested = Math.max(1, requested);
        int normalizedAbsolute = Math.max(1, absoluteMax);
        if (request == null) {
            return Math.min(normalizedRequested, normalizedAbsolute);
        }

        Object clientCapObj = request.getAttribute(AccessControlInterceptor.ATTR_MAX_RESULTS_PER_REQUEST);
        if (clientCapObj instanceof Integer clientCap) {
            return Math.min(normalizedRequested, Math.min(normalizedAbsolute, Math.max(1, clientCap)));
        }
        return Math.min(normalizedRequested, normalizedAbsolute);
    }

    private Optional<Integer> resolveFromVersion(String datasetName, Integer fromVersion, int toVersion, boolean publishedOnly) {
        if (fromVersion != null && fromVersion > 0 && fromVersion != toVersion) {
            return Optional.of(fromVersion);
        }
        return metadataService.previousDatasetVersion(datasetName, toVersion, publishedOnly);
    }
}
