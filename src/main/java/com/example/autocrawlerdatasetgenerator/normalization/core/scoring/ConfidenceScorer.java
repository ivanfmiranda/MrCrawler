package com.example.autocrawlerdatasetgenerator.normalization.core.scoring;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.ValidationOutcome;

import java.util.List;

public interface ConfidenceScorer {
    double score(Entity entity, List<ValidationOutcome> outcomes);
}
