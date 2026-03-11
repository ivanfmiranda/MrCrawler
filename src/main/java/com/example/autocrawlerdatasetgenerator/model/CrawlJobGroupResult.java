package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;
import java.util.Map;

public record CrawlJobGroupResult(
        boolean ok,
        String jobGroupId,
        String jobName,
        int totalRuns,
        int succeededRuns,
        int failedRuns,
        String error,
        List<SeedRunResult> runs
) {
    public record SeedRunResult(
            String seed,
            String seedSlug,
            String seedHash,
            boolean ok,
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            String error,
            String runId,
            String datasetName,
            int datasetVersion,
            Map<String, Long> stats
    ) {
    }
}
