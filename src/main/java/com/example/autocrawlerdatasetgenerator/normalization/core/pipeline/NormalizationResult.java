package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Relation;

import java.util.List;
import java.util.Map;

public record NormalizationResult(
        String profile,
        List<String> extractorsApplied,
        List<Entity> entities,
        List<Relation> relations,
        List<NormalizationMergeRecord> merges,
        int duplicatesSkipped,
        int rejectedByValidators,
        int validationsTotal,
        double averageConfidence,
        Map<String, Long> extractorEntityCounts,
        NormalizationRunManifest manifest,
        NormalizationReport report,
        List<String> notes
) {
}
