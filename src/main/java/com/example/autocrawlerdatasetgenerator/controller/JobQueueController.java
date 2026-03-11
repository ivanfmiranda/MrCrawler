package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.CrawlQueueRequest;
import com.example.autocrawlerdatasetgenerator.model.ExportQueueRequest;
import com.example.autocrawlerdatasetgenerator.model.QueueJobResult;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.JobQueueService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class JobQueueController {
    private final JobQueueService jobQueueService;
    private final ApiAccessService apiAccessService;

    public JobQueueController(JobQueueService jobQueueService, ApiAccessService apiAccessService) {
        this.jobQueueService = jobQueueService;
        this.apiAccessService = apiAccessService;
    }

    @PostMapping("/queue/crawl")
    public ResponseEntity<?> enqueueCrawl(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid CrawlQueueRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            QueueJobResult queued = jobQueueService.enqueueCrawl(request);
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(queued);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid crawl queue request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Queue unavailable.")));
        }
    }

    @PostMapping("/queue/export")
    public ResponseEntity<?> enqueueExport(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestBody @Valid ExportQueueRequest request
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        try {
            QueueJobResult queued = jobQueueService.enqueueExport(request);
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(queued);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", safeError(e, "Invalid export queue request.")));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", safeError(e, "Queue unavailable.")));
        }
    }

    @GetMapping("/queue/jobs")
    public ResponseEntity<?> listJobs(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        List<QueueJobResult> jobs = jobQueueService.listJobs(status, limit, tenantId);
        return ResponseEntity.ok(jobs);
    }

    @GetMapping("/queue/jobs/{jobId}")
    public ResponseEntity<?> jobById(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("jobId") String jobId
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return jobQueueService.jobById(jobId)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Queue job not found.")));
    }

    @PostMapping("/queue/jobs/{jobId}/cancel")
    public ResponseEntity<?> cancelJob(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("jobId") String jobId
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        boolean cancelled = jobQueueService.cancelJob(jobId);
        if (!cancelled) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Queue job not found."));
        }
        return ResponseEntity.ok(Map.of("jobId", jobId, "cancelled", true));
    }

    @PostMapping("/queue/jobs/{jobId}/requeue")
    public ResponseEntity<?> requeueJob(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @PathVariable("jobId") String jobId
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        boolean requeued = jobQueueService.requeueJob(jobId);
        if (!requeued) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Queue job not eligible for requeue."));
        }
        return ResponseEntity.ok(Map.of("jobId", jobId, "requeued", true));
    }

    @GetMapping("/queue/dead-letter")
    public ResponseEntity<?> listDeadLetter(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "jobType", required = false) String jobType,
            @RequestParam(value = "limit", defaultValue = "100") int limit
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return ResponseEntity.ok(jobQueueService.listDeadLetterJobs(limit, tenantId, jobType));
    }

    @PostMapping("/queue/workers/run-once")
    public ResponseEntity<?> runWorkerOnce(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        int processed = jobQueueService.processBatchOnce();
        return ResponseEntity.ok(Map.of(
                "processed", processed,
                "workerEnabled", jobQueueService.isWorkerEnabled()
        ));
    }

    @GetMapping("/queue/health")
    public ResponseEntity<?> queueHealth(
            @RequestHeader(value = "X-Admin-Token", required = false) String adminToken
    ) {
        ResponseEntity<Map<String, String>> authFailure = validateAdmin(adminToken);
        if (authFailure != null) {
            return authFailure;
        }
        return ResponseEntity.ok(jobQueueService.workerHealth());
    }

    private ResponseEntity<Map<String, String>> validateAdmin(String adminToken) {
        if (!jobQueueService.isEnabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Job queue is disabled."));
        }
        if (!apiAccessService.hasAdminTokenConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Admin token is not configured."));
        }
        if (!apiAccessService.isAdminTokenValid(adminToken)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid admin token."));
        }
        return null;
    }

    private static String safeError(Exception e, String fallback) {
        if (e == null || e.getMessage() == null || e.getMessage().isBlank()) {
            return fallback;
        }
        return e.getMessage();
    }
}
