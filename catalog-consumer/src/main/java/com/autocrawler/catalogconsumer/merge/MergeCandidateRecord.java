package com.autocrawler.catalogconsumer.merge;

import com.autocrawler.catalogconsumer.ingest.DiscoverRecord;

public record MergeCandidateRecord(
        DiscoverRecord record,
        String mergeKey,
        String mergeReason,
        String normalizedTitle
) {
}
