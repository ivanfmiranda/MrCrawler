package com.autocrawler.catalogconsumer.web;

import com.autocrawler.catalogconsumer.domain.enums.DatasetMode;
import com.autocrawler.catalogconsumer.dto.ImportRequestDto;
import com.autocrawler.catalogconsumer.service.CatalogQueryService;
import com.autocrawler.catalogconsumer.service.ImportOrchestratorService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class CatalogUiController {
    private final ImportOrchestratorService importOrchestratorService;
    private final CatalogQueryService catalogQueryService;

    public CatalogUiController(ImportOrchestratorService importOrchestratorService, CatalogQueryService catalogQueryService) {
        this.importOrchestratorService = importOrchestratorService;
        this.catalogQueryService = catalogQueryService;
    }

    @GetMapping("/")
    public String home(@RequestParam(name = "q", required = false, defaultValue = "") String query, Model model) {
        model.addAttribute("runs", importOrchestratorService.latestRuns());
        model.addAttribute("metrics", catalogQueryService.latestMetrics());
        model.addAttribute("parts", catalogQueryService.searchParts(query, 20));
        model.addAttribute("query", query);
        return "index";
    }

    @PostMapping("/import-form")
    public String importForm(
            @RequestParam("inputPath") String inputPath,
            @RequestParam("datasetName") String datasetName,
            @RequestParam("datasetVersion") int datasetVersion,
            @RequestParam(name = "mode", defaultValue = "DISCOVER") String mode,
            @RequestParam(name = "target", defaultValue = "marketplace-ml") String target,
            @RequestParam(name = "sampleLimit", defaultValue = "0") int sampleLimit
    ) {
        ImportRequestDto request = new ImportRequestDto();
        request.setInputPath(inputPath);
        request.setDatasetName(datasetName);
        request.setDatasetVersion(datasetVersion);
        request.setMode("CATALOG".equalsIgnoreCase(mode) ? DatasetMode.CATALOG : DatasetMode.DISCOVER);
        request.setTarget(target);
        request.setSampleLimit(sampleLimit);
        request.setPersistRawRecords(true);
        importOrchestratorService.startImport(request);
        return "redirect:/";
    }
}
