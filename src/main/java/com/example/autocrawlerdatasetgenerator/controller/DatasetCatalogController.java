package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.DatasetCatalogCard;
import com.example.autocrawlerdatasetgenerator.model.DatasetCatalogDetail;
import com.example.autocrawlerdatasetgenerator.service.DatasetCatalogService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@RestController
public class DatasetCatalogController {
    private final DatasetCatalogService datasetCatalogService;

    public DatasetCatalogController(DatasetCatalogService datasetCatalogService) {
        this.datasetCatalogService = datasetCatalogService;
    }

    @GetMapping("/catalog/datasets")
    public ResponseEntity<?> listCatalogDatasets(
            @RequestParam(value = "limit", defaultValue = "50") int limit
    ) {
        if (!datasetCatalogService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }
        List<DatasetCatalogCard> cards = datasetCatalogService.listPublicCards(limit);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                .body(cards);
    }

    @GetMapping("/catalog/datasets/{name}")
    public ResponseEntity<?> catalogDatasetDetail(
            @PathVariable("name") String datasetName,
            @RequestParam(value = "sampleLimit", defaultValue = "10") int sampleLimit
    ) {
        if (!datasetCatalogService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata is disabled."));
        }
        return datasetCatalogService.detail(datasetName, sampleLimit)
                .<ResponseEntity<?>>map(detail -> ResponseEntity.ok()
                        .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                        .body(detail))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Dataset not found.")));
    }

    @GetMapping("/catalog/health")
    public ResponseEntity<?> catalogHealth() {
        return ResponseEntity.ok(datasetCatalogService.healthSnapshot());
    }
}
