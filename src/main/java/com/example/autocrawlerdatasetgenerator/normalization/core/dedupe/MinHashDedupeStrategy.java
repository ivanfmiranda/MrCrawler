package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;

import java.util.ArrayList;
import java.util.List;

public class MinHashDedupeStrategy implements EntityDedupeStrategy {
    private record Entry(int[] signature, String entityId) {}

    private final double similarityThreshold;
    private final int numHashes;
    private final int shingleSize;
    private final List<Entry> seenSignatures = new ArrayList<>();
    private final String scope;

    public MinHashDedupeStrategy() {
        this(0.85d, 64, 3, "run");
    }

    public MinHashDedupeStrategy(double similarityThreshold, int numHashes, int shingleSize) {
        this(similarityThreshold, numHashes, shingleSize, "run");
    }

    public MinHashDedupeStrategy(double similarityThreshold, int numHashes, int shingleSize, String scope) {
        this.similarityThreshold = clamp01(similarityThreshold);
        this.numHashes = Math.max(8, Math.min(128, numHashes));
        this.shingleSize = Math.max(1, Math.min(6, shingleSize));
        this.scope = scope == null || scope.isBlank() ? "run" : scope.trim().toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public String id() {
        return "minhash";
    }

    @Override
    public synchronized DedupeDecision evaluateAndRemember(Entity entity) {
        String canonical = entity == null ? "" : entity.canonicalText();
        int[] signature = TextFingerprintUtils.minHashSignature(canonical, numHashes, shingleSize);
        for (Entry seen : seenSignatures) {
            double similarity = TextFingerprintUtils.signatureSimilarity(seen.signature(), signature);
            if (similarity >= similarityThreshold) {
                return DedupeDecision.duplicate(
                        Integer.toString(signatureHash(seen.signature())),
                        seen.entityId(),
                        similarity,
                        id(),
                        scope
                );
            }
        }
        String entityId = entity == null ? "" : entity.id();
        seenSignatures.add(new Entry(signature, entityId));
        return DedupeDecision.unique(Integer.toString(signatureHash(signature)), entityId, id(), scope);
    }

    private static int signatureHash(int[] signature) {
        int h = 1;
        for (int value : signature) {
            h = 31 * h + value;
        }
        return h;
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.85d;
        }
        return Math.max(0d, Math.min(1d, value));
    }
}
