package com.autocrawler.catalogconsumer.service.model;

import java.util.List;

public record CatalogBuildResult(
        List<String> partIds,
        long canonicalParts,
        long mergeDecisions,
        long sourceEvidenceRows
) {
}
