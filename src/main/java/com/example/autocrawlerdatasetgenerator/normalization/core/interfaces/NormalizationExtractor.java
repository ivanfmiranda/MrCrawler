package com.example.autocrawlerdatasetgenerator.normalization.core.interfaces;

import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.ExtractionBatch;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;

public interface NormalizationExtractor {
    String id();

    boolean supports(NormalizationInput input);

    ExtractionBatch extract(NormalizationInput input);
}
