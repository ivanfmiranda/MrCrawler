package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;

public record AdminDatasetRegistryGroup(
        String datasetName,
        List<AdminDatasetRegistryVersionRow> versions
) {
}
