package com.autocrawler.catalogconsumer.api;

import com.autocrawler.catalogconsumer.dto.ImportRequestDto;
import com.autocrawler.catalogconsumer.dto.ImportRunDto;
import com.autocrawler.catalogconsumer.service.ImportOrchestratorService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class ImportController {
    private final ImportOrchestratorService importOrchestratorService;

    public ImportController(ImportOrchestratorService importOrchestratorService) {
        this.importOrchestratorService = importOrchestratorService;
    }

    @PostMapping("/import")
    public ResponseEntity<ImportRunDto> startImport(@Valid @RequestBody ImportRequestDto request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(importOrchestratorService.startImport(request));
    }

    @GetMapping("/import/runs")
    public List<ImportRunDto> latestRuns() {
        return importOrchestratorService.latestRuns();
    }

    @GetMapping("/import/runs/{runId}")
    public ResponseEntity<ImportRunDto> runById(@PathVariable UUID runId) {
        ImportRunDto run = importOrchestratorService.getRun(runId);
        if (run == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(run);
    }
}
