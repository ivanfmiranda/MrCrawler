package com.example.autocrawlerdatasetgenerator.model;

import java.util.Map;

public record CrawlResult(
        boolean ok,
        int pagesFetched,
        int chunksWritten,
        String outputPath,
        String error,
        Map<String, Long> stats,
        String runId,
        String datasetName,
        int datasetVersion
) {
    public static CrawlResult ok(int pagesFetched, int chunksWritten, String outputPath) {
        return ok(pagesFetched, chunksWritten, outputPath, Map.of(), "", "", 0);
    }

    public static CrawlResult ok(
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            Map<String, Long> stats
    ) {
        return ok(pagesFetched, chunksWritten, outputPath, stats, "", "", 0);
    }

    public static CrawlResult ok(
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            Map<String, Long> stats,
            String runId,
            String datasetName,
            int datasetVersion
    ) {
        return new CrawlResult(
                true,
                pagesFetched,
                chunksWritten,
                outputPath,
                null,
                stats,
                runId,
                datasetName,
                datasetVersion
        );
    }

    public static CrawlResult error(int pagesFetched, int chunksWritten, String outputPath, String error) {
        return error(pagesFetched, chunksWritten, outputPath, error, Map.of(), "", "", 0);
    }

    public static CrawlResult error(
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            String error,
            Map<String, Long> stats
    ) {
        return error(pagesFetched, chunksWritten, outputPath, error, stats, "", "", 0);
    }

    public static CrawlResult error(
            int pagesFetched,
            int chunksWritten,
            String outputPath,
            String error,
            Map<String, Long> stats,
            String runId,
            String datasetName,
            int datasetVersion
    ) {
        return new CrawlResult(
                false,
                pagesFetched,
                chunksWritten,
                outputPath,
                error,
                stats,
                runId,
                datasetName,
                datasetVersion
        );
    }
}
