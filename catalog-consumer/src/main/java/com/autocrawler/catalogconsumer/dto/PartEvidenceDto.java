package com.autocrawler.catalogconsumer.dto;

import java.time.Instant;

public record PartEvidenceDto(
        String attributeName,
        String attributeValue,
        String sourceUrl,
        String provenance,
        double confidence,
        Instant createdAt
) {
}
