package com.autocrawler.catalogconsumer.api;

import com.autocrawler.catalogconsumer.dto.MetricsDto;
import com.autocrawler.catalogconsumer.service.CatalogQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/metrics")
public class MetricsController {
    private final CatalogQueryService catalogQueryService;

    public MetricsController(CatalogQueryService catalogQueryService) {
        this.catalogQueryService = catalogQueryService;
    }

    @GetMapping("/latest")
    public MetricsDto latest() {
        return catalogQueryService.latestMetrics();
    }
}
