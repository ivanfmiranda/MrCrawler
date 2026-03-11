package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

public class PerTypeDedupeCoordinator implements DedupeCoordinator {
    private final String scope;
    private final List<Supplier<EntityDedupeStrategy>> strategyFactories;
    private final Map<String, List<EntityDedupeStrategy>> strategiesByType;

    public PerTypeDedupeCoordinator(
            String scope,
            List<Supplier<EntityDedupeStrategy>> strategyFactories
    ) {
        this(scope, strategyFactories, new LinkedHashMap<>());
    }

    public PerTypeDedupeCoordinator(
            String scope,
            List<Supplier<EntityDedupeStrategy>> strategyFactories,
            Map<String, List<EntityDedupeStrategy>> sharedState
    ) {
        this.scope = scope == null || scope.isBlank() ? "run" : scope.trim().toLowerCase(Locale.ROOT);
        this.strategyFactories = strategyFactories == null ? List.of() : List.copyOf(strategyFactories);
        this.strategiesByType = sharedState == null ? new LinkedHashMap<>() : sharedState;
    }

    @Override
    public synchronized DedupeDecision evaluateAndRemember(Entity entity) {
        String entityType = entity == null || entity.type() == null ? "unknown" : entity.type().toLowerCase(Locale.ROOT);
        List<EntityDedupeStrategy> strategies = strategiesByType.computeIfAbsent(entityType, ignored -> buildStrategies());
        DedupeDecision firstUnique = null;
        for (EntityDedupeStrategy strategy : strategies) {
            DedupeDecision decision = strategy.evaluateAndRemember(entity);
            if (firstUnique == null) {
                firstUnique = decision;
            }
            if (decision.duplicate()) {
                return decision;
            }
        }
        return firstUnique == null
                ? DedupeDecision.unique("", "", "none", scope)
                : firstUnique;
    }

    @Override
    public String scope() {
        return scope;
    }

    private List<EntityDedupeStrategy> buildStrategies() {
        List<EntityDedupeStrategy> out = new ArrayList<>();
        for (Supplier<EntityDedupeStrategy> factory : strategyFactories) {
            if (factory == null) {
                continue;
            }
            EntityDedupeStrategy strategy = factory.get();
            if (strategy != null) {
                out.add(strategy);
            }
        }
        return out;
    }
}
