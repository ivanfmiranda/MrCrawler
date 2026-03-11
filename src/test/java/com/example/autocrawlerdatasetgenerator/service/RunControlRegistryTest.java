package com.example.autocrawlerdatasetgenerator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunControlRegistryTest {

    @Test
    void shouldHandlePauseAndCancelSignalsForActiveRun() {
        RunControlRegistry registry = new RunControlRegistry();
        String runId = "run-1";

        registry.registerRunning(runId);
        assertEquals(RunControlRegistry.ControlSignal.NONE, registry.signal(runId));

        assertTrue(registry.requestPause(runId));
        assertEquals(RunControlRegistry.ControlSignal.PAUSE, registry.signal(runId));

        assertTrue(registry.requestCancel(runId));
        assertEquals(RunControlRegistry.ControlSignal.CANCEL, registry.signal(runId));
    }

    @Test
    void shouldRejectRequestsForUnknownRun() {
        RunControlRegistry registry = new RunControlRegistry();
        assertFalse(registry.requestPause("missing"));
        assertFalse(registry.requestCancel("missing"));
        assertEquals(RunControlRegistry.ControlSignal.NONE, registry.signal("missing"));
    }
}
