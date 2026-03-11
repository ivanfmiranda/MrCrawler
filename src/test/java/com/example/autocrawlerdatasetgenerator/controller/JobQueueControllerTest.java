package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.CrawlQueueRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.QueueJobResult;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.JobQueueService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JobQueueControllerTest {

    @Test
    void enqueueCrawlShouldReturnAcceptedWhenAdminTokenIsValid() {
        JobQueueService queueService = mock(JobQueueService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(queueService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(queueService.enqueueCrawl(org.mockito.ArgumentMatchers.any(CrawlQueueRequest.class)))
                .thenReturn(new QueueJobResult(
                        "job-1",
                        "CRAWL",
                        "k1",
                        null,
                        "QUEUED",
                        0,
                        3,
                        "2026-02-24T00:00:00Z",
                        "2026-02-24T00:00:00Z",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ));

        JobQueueController controller = new JobQueueController(queueService, accessService);
        CrawlRequest crawlRequest = new CrawlRequest();
        crawlRequest.setTerms(java.util.List.of("snapdragon"));
        crawlRequest.setSeeds(java.util.List.of("https://example.com"));
        CrawlQueueRequest request = new CrawlQueueRequest();
        request.setRequest(crawlRequest);

        ResponseEntity<?> response = controller.enqueueCrawl("secret", request);
        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
    }

    @Test
    void enqueueExportShouldReturnUnauthorizedWhenAdminTokenIsInvalid() {
        JobQueueService queueService = mock(JobQueueService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(queueService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("bad")).thenReturn(false);

        JobQueueController controller = new JobQueueController(queueService, accessService);
        com.example.autocrawlerdatasetgenerator.model.ExportQueueRequest request =
                new com.example.autocrawlerdatasetgenerator.model.ExportQueueRequest();
        request.setDatasetName("phones");
        request.setDatasetVersion(1);

        ResponseEntity<?> response = controller.enqueueExport("bad", request);
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }

    @Test
    void cancelJobShouldReturnNotFoundWhenJobDoesNotExist() {
        JobQueueService queueService = mock(JobQueueService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(queueService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(queueService.cancelJob("missing")).thenReturn(false);

        JobQueueController controller = new JobQueueController(queueService, accessService);
        ResponseEntity<?> response = controller.cancelJob("secret", "missing");
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void requeueJobShouldReturnOkWhenJobIsEligible() {
        JobQueueService queueService = mock(JobQueueService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(queueService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(queueService.requeueJob("job-1")).thenReturn(true);

        JobQueueController controller = new JobQueueController(queueService, accessService);
        ResponseEntity<?> response = controller.requeueJob("secret", "job-1");
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void listDeadLetterShouldReturnOkWhenAdminTokenIsValid() {
        JobQueueService queueService = mock(JobQueueService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        when(queueService.isEnabled()).thenReturn(true);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(queueService.listDeadLetterJobs(50, null, null)).thenReturn(java.util.List.of());

        JobQueueController controller = new JobQueueController(queueService, accessService);
        ResponseEntity<?> response = controller.listDeadLetter("secret", null, null, 50);
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }
}
