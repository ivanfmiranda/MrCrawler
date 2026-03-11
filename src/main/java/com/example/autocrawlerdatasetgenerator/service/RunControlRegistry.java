package com.example.autocrawlerdatasetgenerator.service;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class RunControlRegistry {
    private final Map<String, RunControl> controlsByRunId = new ConcurrentHashMap<>();

    public void registerRunning(String runId) {
        if (runId == null || runId.isBlank()) {
            return;
        }
        RunControl control = controlsByRunId.computeIfAbsent(runId, ignored -> new RunControl());
        control.running.set(true);
        control.pauseRequested.set(false);
        control.cancelRequested.set(false);
    }

    public void unregister(String runId) {
        if (runId == null || runId.isBlank()) {
            return;
        }
        controlsByRunId.remove(runId);
    }

    public boolean requestPause(String runId) {
        RunControl control = controlsByRunId.get(runId);
        if (control == null || !control.running.get()) {
            return false;
        }
        control.pauseRequested.set(true);
        control.pauseRequestedAt.compareAndSet(null, Instant.now());
        return true;
    }

    public boolean requestCancel(String runId) {
        RunControl control = controlsByRunId.get(runId);
        if (control == null || !control.running.get()) {
            return false;
        }
        control.cancelRequested.set(true);
        control.cancelRequestedAt.compareAndSet(null, Instant.now());
        return true;
    }

    public ControlSignal signal(String runId) {
        RunControl control = controlsByRunId.get(runId);
        if (control == null || !control.running.get()) {
            return ControlSignal.NONE;
        }
        if (control.cancelRequested.get()) {
            return ControlSignal.CANCEL;
        }
        if (control.pauseRequested.get()) {
            return ControlSignal.PAUSE;
        }
        return ControlSignal.NONE;
    }

    public ControlState state(String runId) {
        RunControl control = controlsByRunId.get(runId);
        if (control == null) {
            return new ControlState(runId, false, false, false, null, null);
        }
        return new ControlState(
                runId,
                control.running.get(),
                control.pauseRequested.get(),
                control.cancelRequested.get(),
                control.pauseRequestedAt.get(),
                control.cancelRequestedAt.get()
        );
    }

    private static class RunControl {
        private final AtomicBoolean running = new AtomicBoolean(false);
        private final AtomicBoolean pauseRequested = new AtomicBoolean(false);
        private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
        private final AtomicReference<Instant> pauseRequestedAt = new AtomicReference<>();
        private final AtomicReference<Instant> cancelRequestedAt = new AtomicReference<>();
    }

    public enum ControlSignal {
        NONE,
        PAUSE,
        CANCEL
    }

    public record ControlState(
            String runId,
            boolean running,
            boolean pauseRequested,
            boolean cancelRequested,
            Instant pauseRequestedAt,
            Instant cancelRequestedAt
    ) {
    }
}
