package com.autocrawler.catalogconsumer.api;

import com.autocrawler.catalogconsumer.dto.PartDto;
import com.autocrawler.catalogconsumer.dto.PartEvidenceDto;
import com.autocrawler.catalogconsumer.service.CatalogQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/parts")
public class PartController {
    private final CatalogQueryService catalogQueryService;

    public PartController(CatalogQueryService catalogQueryService) {
        this.catalogQueryService = catalogQueryService;
    }

    @GetMapping
    public List<PartDto> search(
            @RequestParam(name = "query", required = false, defaultValue = "") String query,
            @RequestParam(name = "limit", required = false, defaultValue = "50") int limit
    ) {
        return catalogQueryService.searchParts(query, limit);
    }

    @GetMapping("/{id}")
    public ResponseEntity<PartDto> partById(@PathVariable String id) {
        PartDto part = catalogQueryService.getPart(id);
        if (part == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(part);
    }

    @GetMapping("/{id}/evidence")
    public List<PartEvidenceDto> evidence(@PathVariable String id) {
        return catalogQueryService.getEvidence(id);
    }
}
