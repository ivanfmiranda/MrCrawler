package com.example.autocrawlerdatasetgenerator.model;

import java.util.List;

public record RunProductCandidateSample(
        String sourceUrl,
        String candidateUrl,
        String canonicalUrl,
        String anchorText,
        double score,
        List<String> reasons
) {
}
