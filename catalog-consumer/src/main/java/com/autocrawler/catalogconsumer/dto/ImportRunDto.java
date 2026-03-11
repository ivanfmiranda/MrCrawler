package com.autocrawler.catalogconsumer.dto;

import com.autocrawler.catalogconsumer.domain.enums.ImportRunStatus;

import java.time.Instant;
import java.util.UUID;

public record ImportRunDto(
        UUID id,
        ImportRunStatus status,
        String inputPath,
        long linesRead,
        long recordsParsed,
        long recordsRejected,
        long canonicalParts,
        long rowsOutAll,
        long rowsOutReady,
        String errorMessage,
        Instant startedAt,
        Instant endedAt
) {
}
