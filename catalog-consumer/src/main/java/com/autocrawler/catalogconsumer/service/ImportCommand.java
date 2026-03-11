package com.autocrawler.catalogconsumer.service;

import com.autocrawler.catalogconsumer.domain.enums.DatasetMode;

public record ImportCommand(
        String inputPath,
        String datasetName,
        int datasetVersion,
        DatasetMode mode,
        boolean persistRawRecords,
        String target,
        int sampleLimit
) {
}
