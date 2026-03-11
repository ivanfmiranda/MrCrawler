package com.example.autocrawlerdatasetgenerator.normalization.domain.autoparts;

import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationExtractor;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.ExtractionBatch;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import org.springframework.stereotype.Component;

@Component
public class AutoPartsLlmOptionalExtractor implements NormalizationExtractor {
    @Override
    public String id() {
        return "llm_optional";
    }

    @Override
    public boolean supports(NormalizationInput input) {
        return input != null;
    }

    @Override
    public ExtractionBatch extract(NormalizationInput input) {
        return ExtractionBatch.empty().addNote("llm_optional extractor not configured. returning empty.");
    }
}
