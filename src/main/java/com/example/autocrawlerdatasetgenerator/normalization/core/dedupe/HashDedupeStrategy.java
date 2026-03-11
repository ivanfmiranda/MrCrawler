package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class HashDedupeStrategy implements EntityDedupeStrategy {
    private final Map<String, String> seen = new ConcurrentHashMap<>();
    private final String scope;

    public HashDedupeStrategy() {
        this("run");
    }

    public HashDedupeStrategy(String scope) {
        this.scope = scope == null || scope.isBlank() ? "run" : scope.trim().toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public String id() {
        return "hash";
    }

    @Override
    public DedupeDecision evaluateAndRemember(Entity entity) {
        String canonical = entity == null ? "" : entity.canonicalText();
        String fingerprint = TextFingerprintUtils.sha256Hex(canonical);
        String entityId = entity == null ? "" : entity.id();
        String existing = seen.putIfAbsent(fingerprint, entityId);
        if (existing != null) {
            return DedupeDecision.duplicate(fingerprint, existing, 1.0d, id(), scope);
        }
        return DedupeDecision.unique(fingerprint, entityId, id(), scope);
    }
}
