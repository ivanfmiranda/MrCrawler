package com.example.autocrawlerdatasetgenerator.model;

import java.time.Instant;

public record CrawlPageRecord(
        String url,
        int fetchStatus,
        boolean fetchOk,
        long latencyMs,
        Long responseBytes,
        String rawPath,
        Integer textChars,
        String contentHash,
        int chunksWritten,
        Double qualityScore,
        String reasonSkipped,
        String originalBytesSha,
        String decodedTextSha,
        String detectedCharset,
        Boolean decodeFallbackUsed,
        Instant recordedAt
) {
}
