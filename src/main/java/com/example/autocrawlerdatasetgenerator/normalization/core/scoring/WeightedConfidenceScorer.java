package com.example.autocrawlerdatasetgenerator.normalization.core.scoring;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.ValidationOutcome;

import java.util.List;

public class WeightedConfidenceScorer implements ConfidenceScorer {
    @Override
    public double score(Entity entity, List<ValidationOutcome> outcomes) {
        double base = entity == null ? 0.5d : entity.confidence();
        if (outcomes == null || outcomes.isEmpty()) {
            return clamp01(base);
        }

        double multiplier = 1.0d;
        int warns = 0;
        for (ValidationOutcome outcome : outcomes) {
            if (outcome == null) {
                continue;
            }
            if (outcome.decision() == ValidationOutcome.Decision.ERROR) {
                return 0d;
            }
            if (outcome.decision() == ValidationOutcome.Decision.WARN) {
                warns++;
                multiplier *= clamp01(outcome.confidenceMultiplier());
            }
        }
        double warnPenalty = Math.max(0.5d, 1.0d - (warns * 0.05d));
        return clamp01(base * multiplier * warnPenalty);
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, value));
    }
}
