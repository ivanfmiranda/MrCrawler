package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.service.AdminOpsService;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.JobQueueService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class AdminOpsController {
    private final AdminOpsService adminOpsService;
    private final ApiAccessService apiAccessService;
    private final CrawlMetadataService metadataService;
    private final JobQueueService jobQueueService;

    public AdminOpsController(
            AdminOpsService adminOpsService,
            ApiAccessService apiAccessService,
            CrawlMetadataService metadataService,
            JobQueueService jobQueueService
    ) {
        this.adminOpsService = adminOpsService;
        this.apiAccessService = apiAccessService;
        this.metadataService = metadataService;
        this.jobQueueService = jobQueueService;
    }

    @GetMapping("/admin/ops/summary")
    public ResponseEntity<?> summary(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return ResponseEntity.ok(adminOpsService.summary());
    }

    @GetMapping("/admin/ops/runs")
    public ResponseEntity<?> listRuns(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam(value = "dataset", required = false) String dataset,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return ResponseEntity.ok(adminOpsService.listRuns(dataset, status, limit));
    }

    @GetMapping("/admin/ops/runs/{runId}/events")
    public ResponseEntity<?> runEvents(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("runId") String runId,
            @RequestParam(value = "limit", defaultValue = "200") int limit
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return ResponseEntity.ok(adminOpsService.runEvents(runId, limit));
    }

    @GetMapping("/admin/ops/datasets/status")
    public ResponseEntity<?> datasetStatus(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return ResponseEntity.ok(adminOpsService.listDatasetStatus(limit));
    }

    @GetMapping("/admin/ops/datasets/{name}/status")
    public ResponseEntity<?> datasetStatusByName(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("name") String datasetName
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        Map<String, Object> out = adminOpsService.datasetStatusPage(datasetName);
        if (out.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Dataset status not found."));
        }
        return ResponseEntity.ok(out);
    }

    @GetMapping("/admin/ops/queue/dead-letter")
    public ResponseEntity<?> deadLetter(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "jobType", required = false) String jobType,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return ResponseEntity.ok(adminOpsService.deadLetterJobs(tenantId, jobType, limit));
    }

    private ResponseEntity<Map<String, String>> validateAdmin(String adminToken) {
        if (!apiAccessService.hasAdminTokenConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Admin token is not configured."));
        }
        if (!apiAccessService.isAdminTokenValid(adminToken)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid admin token."));
        }
        if (!metadataService.isEnabled() && !jobQueueService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Metadata and queue are disabled."));
        }
        return null;
    }
}
