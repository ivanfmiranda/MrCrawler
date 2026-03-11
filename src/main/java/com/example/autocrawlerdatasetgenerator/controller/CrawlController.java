package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlResult;
import com.example.autocrawlerdatasetgenerator.model.CrawlJobGroupResult;
import com.example.autocrawlerdatasetgenerator.model.CrawlJobRunRequest;
import com.example.autocrawlerdatasetgenerator.service.CrawlJobGroupService;
import com.example.autocrawlerdatasetgenerator.service.CrawlJobService;
import com.example.autocrawlerdatasetgenerator.service.CrawlService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class CrawlController {
    private final CrawlService crawlService;
    private final CrawlJobService crawlJobService;
    private final CrawlJobGroupService crawlJobGroupService;

    public CrawlController(
            CrawlService crawlService,
            CrawlJobService crawlJobService,
            CrawlJobGroupService crawlJobGroupService
    ) {
        this.crawlService = crawlService;
        this.crawlJobService = crawlJobService;
        this.crawlJobGroupService = crawlJobGroupService;
    }

    @PostMapping("/crawl")
    public ResponseEntity<CrawlResult> crawl(HttpServletRequest servletRequest, @RequestBody @Valid CrawlRequest request) {
        CrawlResult result = crawlService.run(request);
        if (result != null && result.runId() != null && !result.runId().isBlank()) {
            servletRequest.setAttribute("runId", result.runId());
        }
        if (result.ok()) {
            return ResponseEntity.ok(result);
        }
        return ResponseEntity.internalServerError().body(result);
    }

    @PostMapping("/crawl/job")
    public ResponseEntity<CrawlResult> crawlJob(HttpServletRequest servletRequest, @RequestBody CrawlJobRunRequest request) {
        try {
            CrawlRequest resolvedRequest = crawlJobService.resolveCrawlRequest(request);
            CrawlResult result = crawlService.run(resolvedRequest);
            if (result != null && result.runId() != null && !result.runId().isBlank()) {
                servletRequest.setAttribute("runId", result.runId());
            }
            if (result.ok()) {
                return ResponseEntity.ok(result);
            }
            return ResponseEntity.internalServerError().body(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(CrawlResult.error(0, 0, "", e.getMessage()));
        }
    }

    @PostMapping("/crawl/job/group")
    public ResponseEntity<CrawlJobGroupResult> crawlJobGroup(@RequestBody CrawlJobRunRequest request) {
        try {
            CrawlJobGroupResult result = crawlJobGroupService.runExpanded(request);
            if (result.ok()) {
                return ResponseEntity.ok(result);
            }
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(result);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                    new CrawlJobGroupResult(
                            false,
                            "",
                            "job",
                            0,
                            0,
                            0,
                            e.getMessage(),
                            List.of()
                    )
            );
        }
    }
}
