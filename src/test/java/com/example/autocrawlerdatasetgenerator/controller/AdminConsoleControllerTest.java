package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.AdminCrawlForm;
import com.example.autocrawlerdatasetgenerator.model.AdminCrawlConfigPreset;
import com.example.autocrawlerdatasetgenerator.model.AdminOpsSummary;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunSummary;
import com.example.autocrawlerdatasetgenerator.model.RunChunkSample;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationQualityGateReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationReport;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationResult;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationRunExecution;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationRunManifest;
import com.example.autocrawlerdatasetgenerator.service.AdminCrawlRunnerService;
import com.example.autocrawlerdatasetgenerator.service.AdminCrawlConfigService;
import com.example.autocrawlerdatasetgenerator.service.AdminArtifactViewService;
import com.example.autocrawlerdatasetgenerator.service.AdminInstanceInfoService;
import com.example.autocrawlerdatasetgenerator.service.AdminOpsService;
import com.example.autocrawlerdatasetgenerator.service.AdminRunTelemetryService;
import com.example.autocrawlerdatasetgenerator.service.AdminTermBankService;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.DatasetExportService;
import com.example.autocrawlerdatasetgenerator.service.NormalizationRunService;
import com.example.autocrawlerdatasetgenerator.service.RunControlService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminConsoleControllerTest {

    @Test
    void dashboardShouldRenderTemplate() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        AdminRunTelemetryService telemetryService = mock(AdminRunTelemetryService.class);
        AdminCrawlRunnerService crawlRunnerService = mock(AdminCrawlRunnerService.class);
        AdminCrawlConfigService crawlConfigService = mock(AdminCrawlConfigService.class);
        AdminArtifactViewService artifactViewService = mock(AdminArtifactViewService.class);
        AdminInstanceInfoService instanceInfoService = mock(AdminInstanceInfoService.class);
        RunControlService runControlService = mock(RunControlService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        NormalizationRunService normalizationRunService = mock(NormalizationRunService.class);

        when(adminOpsService.summary()).thenReturn(new AdminOpsSummary(
                1, 1, 0, 0, 0, 0, 0, 0, Map.of("COMPLETED", 1L)
        ));
        when(adminOpsService.listRuns(null, null, 20)).thenReturn(List.of(
                new CrawlRunSummary(
                        "11111111-1111-1111-1111-111111111111",
                        "cars",
                        1,
                        "COMPLETED",
                        10,
                        5,
                        "dataset.jsonl",
                        null,
                        "2026-01-01T00:00:00Z",
                        "2026-01-01T00:10:00Z",
                        null,
                        null,
                        null
                )
        ));
        when(telemetryService.latest(200)).thenReturn(List.of());

        AdminConsoleController controller = newController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService
        );

        String view = controller.dashboard(new ExtendedModelMap());
        assertEquals("admin/dashboard", view);
    }

    @Test
    void startCrawlShouldRedirectToRunWhenRunIdIsAvailable() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        AdminRunTelemetryService telemetryService = mock(AdminRunTelemetryService.class);
        AdminCrawlRunnerService crawlRunnerService = mock(AdminCrawlRunnerService.class);
        AdminCrawlConfigService crawlConfigService = mock(AdminCrawlConfigService.class);
        AdminArtifactViewService artifactViewService = mock(AdminArtifactViewService.class);
        AdminInstanceInfoService instanceInfoService = mock(AdminInstanceInfoService.class);
        RunControlService runControlService = mock(RunControlService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        NormalizationRunService normalizationRunService = mock(NormalizationRunService.class);

        when(crawlRunnerService.startAsync(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new AdminCrawlRunnerService.StartResult(
                        "launch-1",
                        "22222222-2222-2222-2222-222222222222",
                        "started"
                ));

        AdminConsoleController controller = newController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService
        );
        AdminCrawlForm form = new AdminCrawlForm();
        form.setTerms("autopecas");
        form.setSeeds("https://example.com");

        String redirect = controller.startCrawl(form, new RedirectAttributesModelMap());
        assertEquals("redirect:/admin/runs/22222222-2222-2222-2222-222222222222?started=ok", redirect);
    }

    @Test
    void runNormalizationShouldRenderFragment() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        AdminRunTelemetryService telemetryService = mock(AdminRunTelemetryService.class);
        AdminCrawlRunnerService crawlRunnerService = mock(AdminCrawlRunnerService.class);
        AdminCrawlConfigService crawlConfigService = mock(AdminCrawlConfigService.class);
        AdminArtifactViewService artifactViewService = mock(AdminArtifactViewService.class);
        AdminInstanceInfoService instanceInfoService = mock(AdminInstanceInfoService.class);
        RunControlService runControlService = mock(RunControlService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        NormalizationRunService normalizationRunService = mock(NormalizationRunService.class);

        when(metadataService.listRunChunks("33333333-3333-3333-3333-333333333333", 10)).thenReturn(List.of(
                new RunChunkSample(
                        "33333333-3333-3333-3333-333333333333",
                        "https://example.com/p",
                        "part",
                        "texto",
                        "[]",
                        "2026-01-01T00:00:00Z"
                )
        ));
        when(normalizationRunService.execute(any(String.class), any(String.class), any(List.class), any(List.class), anyBoolean()))
                .thenReturn(defaultExecution());

        AdminConsoleController controller = newController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService
        );
        String view = controller.runNormalization("33333333-3333-3333-3333-333333333333", 10, false, new ExtendedModelMap());

        assertEquals("admin/fragments/normalization :: content", view);
    }

    @Test
    void datasetsShouldExposeSyncCtaWhenDbOnlyIsEmpty() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        AdminRunTelemetryService telemetryService = mock(AdminRunTelemetryService.class);
        AdminCrawlRunnerService crawlRunnerService = mock(AdminCrawlRunnerService.class);
        AdminCrawlConfigService crawlConfigService = mock(AdminCrawlConfigService.class);
        AdminArtifactViewService artifactViewService = mock(AdminArtifactViewService.class);
        AdminInstanceInfoService instanceInfoService = mock(AdminInstanceInfoService.class);
        RunControlService runControlService = mock(RunControlService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        NormalizationRunService normalizationRunService = mock(NormalizationRunService.class);

        when(artifactViewService.listDatasetRegistryGroups()).thenReturn(List.of());
        when(artifactViewService.listDatasetRows("", "", "", null, 0.0d, 200)).thenReturn(List.of());
        when(artifactViewService.datasetRegistryAvailability())
                .thenReturn(new CrawlMetadataService.DatasetRegistryAvailability(true, true, 0L, ""));
        when(artifactViewService.datasetsSourceMode()).thenReturn("db_only");
        when(artifactViewService.allowFallbackOnEmpty()).thenReturn(false);
        when(metadataService.isEnabled()).thenReturn(true);
        when(metadataService.listDatasets()).thenReturn(List.of());

        AdminConsoleController controller = newController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService
        );

        ExtendedModelMap model = new ExtendedModelMap();
        String view = controller.datasets("", "", "", "", 0.0d, 200, model);

        assertEquals("admin/datasets", view);
        assertEquals(true, model.getAttribute("showDatasetsSyncCta"));
        assertTrue((Boolean) model.getAttribute("datasetsDbReachable"));
    }

    @Test
    void downloadNormalizationShouldReturnJsonAttachment() throws Exception {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        AdminRunTelemetryService telemetryService = mock(AdminRunTelemetryService.class);
        AdminCrawlRunnerService crawlRunnerService = mock(AdminCrawlRunnerService.class);
        AdminCrawlConfigService crawlConfigService = mock(AdminCrawlConfigService.class);
        AdminArtifactViewService artifactViewService = mock(AdminArtifactViewService.class);
        AdminInstanceInfoService instanceInfoService = mock(AdminInstanceInfoService.class);
        RunControlService runControlService = mock(RunControlService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        NormalizationRunService normalizationRunService = mock(NormalizationRunService.class);

        when(metadataService.listRunChunks("44444444-4444-4444-4444-444444444444", 5)).thenReturn(List.of());
        when(normalizationRunService.execute(any(String.class), any(String.class), any(List.class), any(List.class), anyBoolean()))
                .thenReturn(defaultExecution());

        AdminConsoleController controller = newController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService
        );
        ResponseEntity<String> response = controller.downloadNormalization("44444444-4444-4444-4444-444444444444", 5);

        assertEquals(200, response.getStatusCode().value());
        assertTrue(response.getHeaders().getFirst("Content-Disposition").contains("normalization-44444444-4444-4444-4444-444444444444.json"));
    }

    @Test
    void crawlFormShouldLoadSelectedConfigWhenPresent() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        AdminRunTelemetryService telemetryService = mock(AdminRunTelemetryService.class);
        AdminCrawlRunnerService crawlRunnerService = mock(AdminCrawlRunnerService.class);
        AdminCrawlConfigService crawlConfigService = mock(AdminCrawlConfigService.class);
        AdminArtifactViewService artifactViewService = mock(AdminArtifactViewService.class);
        AdminInstanceInfoService instanceInfoService = mock(AdminInstanceInfoService.class);
        RunControlService runControlService = mock(RunControlService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        NormalizationRunService normalizationRunService = mock(NormalizationRunService.class);

        AdminCrawlForm savedForm = new AdminCrawlForm();
        savedForm.setDatasetName("saved-dataset");
        AdminCrawlConfigPreset preset = new AdminCrawlConfigPreset(
                "cfg-1",
                "discover-default",
                savedForm,
                "2026-01-01T00:00:00Z",
                "2026-01-01T00:00:00Z"
        );
        when(crawlConfigService.loadConfig("cfg-1")).thenReturn(Optional.of(preset));
        when(crawlConfigService.listConfigs()).thenReturn(List.of(preset));

        AdminConsoleController controller = newController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService
        );

        ExtendedModelMap model = new ExtendedModelMap();
        String view = controller.crawlForm("cfg-1", model);

        assertEquals("admin/crawl-form", view);
        assertEquals("saved-dataset", ((AdminCrawlForm) model.getAttribute("form")).getDatasetName());
        assertEquals("cfg-1", model.getAttribute("selectedConfigId"));
        assertEquals("discover-default", model.getAttribute("configName"));
    }

    @Test
    void saveCrawlConfigShouldRedirectToSelectedConfig() {
        AdminOpsService adminOpsService = mock(AdminOpsService.class);
        CrawlMetadataService metadataService = mock(CrawlMetadataService.class);
        AdminRunTelemetryService telemetryService = mock(AdminRunTelemetryService.class);
        AdminCrawlRunnerService crawlRunnerService = mock(AdminCrawlRunnerService.class);
        AdminCrawlConfigService crawlConfigService = mock(AdminCrawlConfigService.class);
        AdminArtifactViewService artifactViewService = mock(AdminArtifactViewService.class);
        AdminInstanceInfoService instanceInfoService = mock(AdminInstanceInfoService.class);
        RunControlService runControlService = mock(RunControlService.class);
        DatasetExportService exportService = mock(DatasetExportService.class);
        NormalizationRunService normalizationRunService = mock(NormalizationRunService.class);

        when(crawlConfigService.saveConfig(any(String.class), any(AdminCrawlForm.class)))
                .thenReturn(new AdminCrawlConfigService.SaveResult(true, "cfg-2", "preset-name", ""));

        AdminConsoleController controller = newController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService
        );

        RedirectAttributesModelMap redirectAttributes = new RedirectAttributesModelMap();
        String redirect = controller.saveCrawlConfig(new AdminCrawlForm(), "preset-name", redirectAttributes);

        assertEquals("redirect:/admin/crawl?configId=cfg-2", redirect);
    }

    private static AdminConsoleController newController(
            AdminOpsService adminOpsService,
            CrawlMetadataService metadataService,
            AdminRunTelemetryService telemetryService,
            AdminCrawlRunnerService crawlRunnerService,
            AdminCrawlConfigService crawlConfigService,
            AdminArtifactViewService artifactViewService,
            AdminInstanceInfoService instanceInfoService,
            RunControlService runControlService,
            DatasetExportService exportService,
            NormalizationRunService normalizationRunService
    ) {
        AdminTermBankService termBankService = mock(AdminTermBankService.class);
        when(termBankService.listTerms(org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of());
        return new AdminConsoleController(
                adminOpsService,
                metadataService,
                telemetryService,
                crawlRunnerService,
                crawlConfigService,
                artifactViewService,
                instanceInfoService,
                runControlService,
                exportService,
                normalizationRunService,
                termBankService
        );
    }

    private static NormalizationRunExecution defaultExecution() {
        NormalizationResult result = new NormalizationResult(
                "autoparts",
                List.of("regex"),
                List.of(),
                List.of(),
                List.of(),
                0,
                0,
                0,
                0d,
                Map.of("regex", 1L),
                new NormalizationRunManifest("autoparts", List.of("regex"), "dev", "fp", "run", "a", "b", 0, 0, 0),
                new NormalizationReport(Map.of(), Map.of(), 0d, Map.of(), List.of(), List.of()),
                List.of()
        );
        return new NormalizationRunExecution(
                "norm-1",
                "",
                "PUBLISHED",
                true,
                "artifact+metadata",
                "normalization-artifacts/norm-1/normalization-result.json.gz",
                "abc",
                new NormalizationQualityGateReport(true, true, 0.9d, List.of(), Map.of()),
                result
        );
    }
}
