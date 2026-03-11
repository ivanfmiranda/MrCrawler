package com.example.autocrawlerdatasetgenerator.core;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class QualityEvaluator {
    public QualityAssessment assess(
            String title,
            String text,
            int linkCount,
            int minTextChars,
            double minQualityScore
    ) {
        String safeTitle = title == null ? "" : title.trim();
        String safeText = text == null ? "" : text.trim();
        int textChars = safeText.length();

        if (textChars < Math.max(1, minTextChars)) {
            return new QualityAssessment(score(0, 0, 0, titleQualityScore(safeTitle)), "LOW_TEXT_CHARS", false);
        }

        TokenStats tokenStats = tokenStats(safeText);
        double uniqueRatio = tokenStats.total() == 0
                ? 0d
                : tokenStats.unique() / (double) tokenStats.total();
        double linkToTextRatio = linkCount / (double) Math.max(1, tokenStats.total() / 40);

        double textScore = clamp01(textChars / 1500d);
        double uniqueScore = clamp01(uniqueRatio);
        double linkScore = clamp01(1d - Math.max(0d, linkToTextRatio - 0.35d));
        double titleScore = titleQualityScore(safeTitle);
        double quality = score(textScore, uniqueScore, linkScore, titleScore);

        String reason = "OK";
        if (uniqueScore < 0.25d) {
            reason = "LOW_UNIQUE_TEXT_RATIO";
        } else if (linkToTextRatio > 1.2d) {
            reason = "HIGH_LINK_TO_TEXT_RATIO";
        } else if (titleScore < 0.4d) {
            reason = "LOW_TITLE_QUALITY";
        }

        boolean pass = quality >= clamp01(minQualityScore);
        if (!pass && "OK".equals(reason)) {
            reason = "LOW_QUALITY_SCORE";
        }
        return new QualityAssessment(quality, reason, pass);
    }

    private static TokenStats tokenStats(String text) {
        String[] tokens = text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
        int total = 0;
        Set<String> unique = new HashSet<>();
        for (String token : tokens) {
            if (token == null || token.isBlank()) {
                continue;
            }
            total++;
            unique.add(token);
        }
        return new TokenStats(total, unique.size());
    }

    private static double titleQualityScore(String title) {
        if (title == null || title.isBlank()) {
            return 0.1d;
        }
        String low = title.toLowerCase(Locale.ROOT);
        if (low.equals("home") || low.equals("login") || low.contains("404") || low.contains("not found")) {
            return 0.1d;
        }
        if (title.length() < 4) {
            return 0.2d;
        }
        if (title.length() < 10) {
            return 0.5d;
        }
        return 1d;
    }

    private static double score(double textScore, double uniqueScore, double linkScore, double titleScore) {
        return clamp01((textScore * 0.35d) + (uniqueScore * 0.35d) + (linkScore * 0.20d) + (titleScore * 0.10d));
    }

    private static double clamp01(double value) {
        return Math.max(0d, Math.min(1d, value));
    }

    private record TokenStats(int total, int unique) {
    }

    public record QualityAssessment(double score, String reason, boolean pass) {
    }
}
