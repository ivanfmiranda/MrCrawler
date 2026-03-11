package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.AdminOpsSummary;
import com.example.autocrawlerdatasetgenerator.service.AdminOpsService;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.JobQueueService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminOpsControllerTest {

    @Test
    void summaryShouldReturnOkWhenAdminTokenIsValid() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        JobQueueService queueService = mock(JobQueueService.class);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("secret")).thenReturn(true);
        when(metadataService.isEnabled()).thenReturn(true);
        when(adminOpsService.summary()).thenReturn(new AdminOpsSummary(
                1, 10, 1, 2, 3, 1, 0, 2, Map.of("RUNNING", 1L)
        ));

        AdminOpsController controller = new AdminOpsController(adminOpsService, accessService, metadataService, queueService);
        ResponseEntity<?> response = controller.summary("secret");
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    @Test
    void summaryShouldReturnUnauthorizedWhenAdminTokenIsInvalid() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        JobQueueService queueService = mock(JobQueueService.class);
        when(accessService.hasAdminTokenConfigured()).thenReturn(true);
        when(accessService.isAdminTokenValid("bad")).thenReturn(false);

        AdminOpsController controller = new AdminOpsController(adminOpsService, accessService, metadataService, queueService);
        ResponseEntity<?> response = controller.summary("bad");
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
    }
}
