package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;

public record DatasetLine(
        String id,
        String url,
        String title,
        String chunk,
        List<String> terms,
        String ts,
        String runId,
        String dataset,
        int datasetVersion
) {
}
