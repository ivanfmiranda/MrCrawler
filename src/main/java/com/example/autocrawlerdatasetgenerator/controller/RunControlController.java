package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.RunControlActionResult;
import com.example.autocrawlerdatasetgenerator.model.RunControlStatusResult;
import com.example.autocrawlerdatasetgenerator.service.RunControlService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RunControlController {
    private final RunControlService runControlService;

    public RunControlController(RunControlService runControlService) {
        this.runControlService = runControlService;
    }

    @GetMapping("/runs/{runId}")
    public ResponseEntity<RunControlStatusResult> status(@PathVariable String runId) {
        RunControlStatusResult result = runControlService.status(runId);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/runs/{runId}/pause")
    public ResponseEntity<RunControlActionResult> pause(@PathVariable String runId) {
        RunControlActionResult result = runControlService.requestPause(runId);
        if (!result.accepted()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(result);
    }

    @PostMapping("/runs/{runId}/cancel")
    public ResponseEntity<RunControlActionResult> cancel(@PathVariable String runId) {
        RunControlActionResult result = runControlService.requestCancel(runId);
        if (!result.accepted()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(result);
    }

    @PostMapping("/runs/{runId}/resume")
    public ResponseEntity<RunControlActionResult> resume(@PathVariable String runId) {
        RunControlActionResult result = runControlService.resume(runId);
        if (!result.accepted()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.accepted().body(result);
    }
}
