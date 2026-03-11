package com.example.autocrawlerdatasetgenerator.normalization.core.interfaces;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;

public interface NormalizationValidator {
    String id();

    boolean supports(Entity entity);

    ValidationOutcome validate(Entity entity, NormalizationInput input);
}
