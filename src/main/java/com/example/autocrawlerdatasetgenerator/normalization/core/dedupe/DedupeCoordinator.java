package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;

public interface DedupeCoordinator {
    DedupeDecision evaluateAndRemember(Entity entity);

    String scope();
}
