package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;

import java.util.ArrayList;
import java.util.List;

public class SimHashDedupeStrategy implements EntityDedupeStrategy {
    private record Entry(long fingerprint, String entityId) {}

    private final int maxDistance;
    private final List<Entry> fingerprints = new ArrayList<>();
    private final String scope;

    public SimHashDedupeStrategy() {
        this(10, "run");
    }

    public SimHashDedupeStrategy(int maxDistance) {
        this(maxDistance, "run");
    }

    public SimHashDedupeStrategy(int maxDistance, String scope) {
        this.maxDistance = Math.max(0, Math.min(63, maxDistance));
        this.scope = scope == null || scope.isBlank() ? "run" : scope.trim().toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public String id() {
        return "simhash";
    }

    @Override
    public synchronized DedupeDecision evaluateAndRemember(Entity entity) {
        String canonical = entity == null ? "" : entity.canonicalText();
        long fingerprint = TextFingerprintUtils.simHash64(canonical);
        for (Entry existing : fingerprints) {
            int distance = TextFingerprintUtils.hammingDistance(existing.fingerprint(), fingerprint);
            if (distance <= maxDistance) {
                double similarity = 1.0d - (distance / 64.0d);
                return DedupeDecision.duplicate(
                        Long.toUnsignedString(existing.fingerprint()),
                        existing.entityId(),
                        similarity,
                        id(),
                        scope
                );
            }
        }
        String entityId = entity == null ? "" : entity.id();
        fingerprints.add(new Entry(fingerprint, entityId));
        return DedupeDecision.unique(Long.toUnsignedString(fingerprint), entityId, id(), scope);
    }
}
