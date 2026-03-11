package com.example.autocrawlerdatasetgenerator.normalization.core.interfaces;

public record ValidationOutcome(
        Decision decision,
        double confidenceMultiplier,
        String reason
) {
    public enum Decision {
        INFO,
        WARN,
        ERROR
    }

    public static ValidationOutcome info() {
        return new ValidationOutcome(Decision.INFO, 1.0d, "");
    }

    public static ValidationOutcome warn(double multiplier, String reason) {
        return new ValidationOutcome(Decision.WARN, clampMultiplier(multiplier), reason == null ? "" : reason.trim());
    }

    public static ValidationOutcome error(String reason) {
        return new ValidationOutcome(Decision.ERROR, 0.0d, reason == null ? "" : reason.trim());
    }

    private static double clampMultiplier(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 1.0d;
        }
        return Math.max(0d, Math.min(1d, value));
    }
}
