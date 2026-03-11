package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.ApiKeyIssueResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.PortalCreateKeyRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalExportRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalMagicLinkRequest;
import com.example.autocrawlerdatasetgenerator.model.PortalMagicLinkResponse;
import com.example.autocrawlerdatasetgenerator.model.PortalSessionResponse;
import com.example.autocrawlerdatasetgenerator.service.AdminOpsService;
import com.example.autocrawlerdatasetgenerator.service.ApiAccessService;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.DatasetExportService;
import com.example.autocrawlerdatasetgenerator.service.PortalAuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PortalControllerTest {

    @Test
    void requestMagicLinkShouldReturnAcceptedWhenPortalEnabled() {
        PortalAuthService portalAuthService = mock(PortalAuthService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        AdminOpsService adminOpsService = mock(AdminOpsService.class);

        when(portalAuthService.isEnabled()).thenReturn(true);
        when(portalAuthService.requestMagicLink(anyString(), anyString(), anyString()))
                .thenReturn(new PortalMagicLinkResponse(
                        true,
                        "user@example.com",
                        "2026-02-24T00:00:00Z",
                        "dev-preview",
                        "http://localhost:8080/portal?token=ml_1"
                ));

        PortalController controller = new PortalController(
                portalAuthService, accessService, metadataService, exportService, adminOpsService
        );
        PortalMagicLinkRequest request = new PortalMagicLinkRequest();
        request.setEmail("user@example.com");

        ResponseEntity<?> response = controller.requestMagicLink(mockRequest(), request);
        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
    }

    @Test
    void createKeyShouldReturnForbiddenWhenCsrfInvalid() {
        PortalAuthService portalAuthService = mock(PortalAuthService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        AdminOpsService adminOpsService = mock(AdminOpsService.class);

        when(portalAuthService.isEnabled()).thenReturn(true);
        when(portalAuthService.sessionFromCookie(anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(tenantUserSession("owner@example.com")));
        when(portalAuthService.validateCsrf("session", "bad")).thenReturn(false);

        PortalController controller = new PortalController(
                portalAuthService, accessService, metadataService, exportService, adminOpsService
        );
        PortalCreateKeyRequest request = new PortalCreateKeyRequest();
        request.setName("main");
        request.setPlan("pro");

        ResponseEntity<?> response = controller.createKey(mockRequest(), "session", "bad", request);
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    }

    @Test
    void datasetsShouldReturnOnlyVisibleForOwner() {
        PortalAuthService portalAuthService = mock(PortalAuthService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        AdminOpsService adminOpsService = mock(AdminOpsService.class);

        when(portalAuthService.isEnabled()).thenReturn(true);
        when(portalAuthService.sessionFromCookie(anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(tenantUserSession("alice@example.com")));
        when(metadataService.isEnabled()).thenReturn(true);
        when(metadataService.listDatasets()).thenReturn(List.of(
                new DatasetSummary("owned-private", "", "", "alice@example.com", "", "private", "", "", "", "", 1, 1, 0.9, ""),
                new DatasetSummary("public-ds", "", "", "bob@example.com", "", "public", "", "", "", "", 1, 1, 0.8, ""),
                new DatasetSummary("hidden", "", "", "bob@example.com", "", "private", "", "", "", "", 1, 1, 0.7, "")
        ));

        PortalController controller = new PortalController(
                portalAuthService, accessService, metadataService, exportService, adminOpsService
        );
        ResponseEntity<?> response = controller.datasets(mockRequest(), "session");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody() instanceof List<?>);
        @SuppressWarnings("unchecked")
        List<DatasetSummary> datasets = (List<DatasetSummary>) response.getBody();
        assertEquals(2, datasets.size());
    }

    @Test
    void requestExportShouldReturnAcceptedWhenQuotaAllows() {
        PortalAuthService portalAuthService = mock(PortalAuthService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        AdminOpsService adminOpsService = mock(AdminOpsService.class);

        when(portalAuthService.isEnabled()).thenReturn(true);
        when(portalAuthService.sessionFromCookie(anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(tenantUserSession("owner@example.com")));
        when(portalAuthService.validateCsrf("session", "csrf-token")).thenReturn(true);
        when(metadataService.isEnabled()).thenReturn(true);
        when(metadataService.listDatasets()).thenReturn(List.of(
                new DatasetSummary("phones", "", "", "owner@example.com", "", "private", "", "", "", "", 2, 2, 0.9, "")
        ));

        ApiAccessService.ApiKeyAuthContext context = new ApiAccessService.ApiKeyAuthContext(
                UUID.randomUUID(),
                "key-id",
                "owner@example.com",
                "customer-1",
                null,
                "pro",
                1000,
                800,
                100,
                1_000_000L,
                4,
                120,
                200,
                200,
                true
        );
        when(accessService.contextForOwnerKeyId("owner@example.com", "key-id")).thenReturn(Optional.of(context));
        when(accessService.checkQuota(context, ApiAccessService.EndpointGroup.EXPORT))
                .thenReturn(ApiAccessService.QuotaDecision.allow());
        when(exportService.requestExport("phones", 2, com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat.JSONL, false))
                .thenReturn(new DatasetExportJobResult(
                        "exp-1",
                        "phones",
                        2,
                        "jsonl",
                        "PENDING",
                        "2026-02-24T00:00:00Z",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ));

        PortalController controller = new PortalController(
                portalAuthService, accessService, metadataService, exportService, adminOpsService
        );
        PortalExportRequest request = new PortalExportRequest();
        request.setKeyId("key-id");
        request.setDatasetName("phones");
        request.setDatasetVersion(2);
        request.setFormat("jsonl");
        request.setForce(false);

        ResponseEntity<?> response = controller.requestExport(mockRequest(), "session", "csrf-token", request);
        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
    }

    @Test
    void listExportsShouldFilterInvisibleDatasets() {
        PortalAuthService portalAuthService = mock(PortalAuthService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        AdminOpsService adminOpsService = mock(AdminOpsService.class);

        when(portalAuthService.isEnabled()).thenReturn(true);
        when(portalAuthService.sessionFromCookie(anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(tenantUserSession("owner@example.com")));
        when(metadataService.isEnabled()).thenReturn(true);
        when(metadataService.listDatasets()).thenReturn(List.of(
                new DatasetSummary("public-ds", "", "", "other@example.com", "", "public", "", "", "", "", 1, 1, 0.8, ""),
                new DatasetSummary("private-owner", "", "", "owner@example.com", "", "private", "", "", "", "", 1, 1, 0.9, ""),
                new DatasetSummary("hidden", "", "", "other@example.com", "", "private", "", "", "", "", 1, 1, 0.7, "")
        ));
        when(exportService.listExportJobs(500)).thenReturn(List.of(
                new DatasetExportJobResult("exp-1", "public-ds", 1, "jsonl", "COMPLETED", "", "", "", "", 100L, "/d1", "/m1", null),
                new DatasetExportJobResult("exp-2", "private-owner", 1, "jsonl", "RUNNING", "", "", "", "", null, null, null, null),
                new DatasetExportJobResult("exp-3", "hidden", 1, "jsonl", "COMPLETED", "", "", "", "", 100L, "/d3", "/m3", null)
        ));

        PortalController controller = new PortalController(
                portalAuthService, accessService, metadataService, exportService, adminOpsService
        );
        ResponseEntity<?> response = controller.listExports(mockRequest(), "session", 50);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody() instanceof List<?>);
        @SuppressWarnings("unchecked")
        List<DatasetExportJobResult> jobs = (List<DatasetExportJobResult>) response.getBody();
        assertEquals(2, jobs.size());
    }

    @Test
    void adminSummaryShouldReturnForbiddenForTenantUser() {
        PortalAuthService portalAuthService = mock(PortalAuthService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        AdminOpsService adminOpsService = mock(AdminOpsService.class);

        when(portalAuthService.isEnabled()).thenReturn(true);
        when(portalAuthService.sessionFromCookie(anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(tenantUserSession("owner@example.com")));

        PortalController controller = new PortalController(
                portalAuthService, accessService, metadataService, exportService, adminOpsService
        );
        ResponseEntity<?> response = controller.adminSummary(mockRequest(), "session");
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    }

    @Test
    void adminSummaryShouldReturnOkForTenantAdmin() {
        PortalAuthService portalAuthService = mock(PortalAuthService.class);
        ApiAccessService accessService = mock(ApiAccessService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        AdminOpsService adminOpsService = mock(AdminOpsService.class);

        when(portalAuthService.isEnabled()).thenReturn(true);
        when(portalAuthService.sessionFromCookie(anyString(), anyString(), anyString()))
                .thenReturn(Optional.of(new PortalSessionResponse(
                        true,
                        "owner@example.com",
                        "tenant_admin",
                        "11111111-1111-1111-1111-111111111111",
                        false,
                        "2026-02-25T00:00:00Z",
                        null
                )));
        when(accessService.ownersForTenant("11111111-1111-1111-1111-111111111111", 5000))
                .thenReturn(java.util.Set.of("owner@example.com"));
        when(adminOpsService.summary("11111111-1111-1111-1111-111111111111", java.util.Set.of("owner@example.com")))
                .thenReturn(new com.example.autocrawlerdatasetgenerator.model.AdminOpsSummary(
                        1, 1, 0, 0, 0, 0, 0, 0, java.util.Map.of("COMPLETED", 1L)
                ));

        PortalController controller = new PortalController(
                portalAuthService, accessService, metadataService, exportService, adminOpsService
        );
        ResponseEntity<?> response = controller.adminSummary(mockRequest(), "session");
        assertEquals(HttpStatus.OK, response.getStatusCode());
    }

    private static PortalSessionResponse tenantUserSession(String owner) {
        return new PortalSessionResponse(
                true,
                owner,
                "tenant_user",
                null,
                false,
                "2026-02-25T00:00:00Z",
                null
        );
    }

    private static HttpServletRequest mockRequest() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(request.isSecure()).thenReturn(false);
        when(request.getHeader(anyString())).thenReturn(null);
        return request;
    }
}
