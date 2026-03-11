package com.example.autocrawlerdatasetgenerator.model;

import java.util.Map;

public record AdminOpsSummary(
        long datasets,
        long runsTotal,
        long runsRunning,
        long runsFailed,
        long queueQueued,
        long queueRunning,
        long queueDeadLetter,
        long queueFailed,
        Map<String, Long> runStatusCounts
) {
}
