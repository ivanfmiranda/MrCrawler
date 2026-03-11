package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;

public interface EntityDedupeStrategy {
    String id();

    DedupeDecision evaluateAndRemember(Entity entity);
}
