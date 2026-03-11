package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;

public record DatasetChangeSummary(
        String datasetName,
        int fromVersion,
        int toVersion,
        long newPages,
        long removedPages,
        long changedPages,
        double changeScore,
        List<String> newPageUrls,
        List<String> removedPageUrls,
        List<DatasetChangedPage> changedPageUrls
) {
}
