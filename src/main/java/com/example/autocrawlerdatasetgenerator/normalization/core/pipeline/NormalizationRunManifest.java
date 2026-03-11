package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import java.util.List;

public record NormalizationRunManifest(
        String profile,
        List<String> extractors,
        String codeVersion,
        String configFingerprint,
        String dedupeScope,
        String startedAt,
        String finishedAt,
        int entities,
        int relations,
        int merged
) {
}
