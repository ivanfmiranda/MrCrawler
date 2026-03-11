package com.autocrawler.catalogconsumer.service.model;

public record ExportResult(
        String allPath,
        String readyPath,
        long rowsOutAll,
        long rowsOutReady
) {
}
