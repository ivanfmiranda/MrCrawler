package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class NormalizationLlmGuardService {
    private final NormalizationProperties properties;
    private final AtomicReference<Instant> windowStart = new AtomicReference<>(Instant.now().truncatedTo(ChronoUnit.MINUTES));
    private final AtomicInteger callsInWindow = new AtomicInteger(0);
    private final AtomicInteger budgetInWindow = new AtomicInteger(0);

    public NormalizationLlmGuardService(NormalizationProperties properties) {
        this.properties = properties;
    }

    public synchronized LlmDecision request(int estimatedCostUnits) {
        NormalizationProperties.Llm llm = properties.getLlm();
        Instant now = Instant.now();
        Instant start = windowStart.get();
        if (start.plus(1, ChronoUnit.MINUTES).isBefore(now)) {
            windowStart.set(now.truncatedTo(ChronoUnit.MINUTES));
            callsInWindow.set(0);
            budgetInWindow.set(0);
        }

        if (!llm.isEnabled()) {
            return decision(false, llm, estimatedCostUnits, "llm_disabled");
        }
        if (callsInWindow.get() >= Math.max(1, llm.getMaxCallsPerMinute())) {
            return decision(false, llm, estimatedCostUnits, "llm_rate_limited");
        }
        int cost = Math.max(1, estimatedCostUnits);
        if (budgetInWindow.get() + cost > Math.max(1, llm.getBudgetPerMinute())) {
            return decision(false, llm, estimatedCostUnits, "llm_budget_exceeded");
        }

        callsInWindow.incrementAndGet();
        budgetInWindow.addAndGet(cost);
        return decision(true, llm, estimatedCostUnits, "llm_allowed");
    }

    private static LlmDecision decision(
            boolean allowed,
            NormalizationProperties.Llm llm,
            int estimatedCostUnits,
            String reason
    ) {
        int estimatedCost = Math.max(1, estimatedCostUnits);
        String fingerprint = "enabled=" + llm.isEnabled()
                + "|timeoutMs=" + llm.getTimeoutMs()
                + "|maxCalls=" + llm.getMaxCallsPerMinute()
                + "|budget=" + llm.getBudgetPerMinute()
                + "|estimatedCost=" + estimatedCost
                + "|reason=" + reason;
        String traceId = sha256(fingerprint).substring(0, 16);
        return new LlmDecision(allowed, traceId, reason, llm.getTimeoutMs());
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (Exception e) {
            return Integer.toHexString((value == null ? "" : value).hashCode());
        }
    }

    public record LlmDecision(
            boolean allowed,
            String traceId,
            String reason,
            int timeoutMs
    ) {
    }
}
