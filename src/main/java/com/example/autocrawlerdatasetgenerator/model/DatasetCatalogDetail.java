package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;

public record DatasetCatalogDetail(
        DatasetCatalogCard card,
        List<DatasetVersionSummary> versions,
        DatasetChangeSummary changelog,
        List<DatasetPageSummary> samplePages,
        List<DatasetChunkSearchHit> sampleChunks
) {
}
