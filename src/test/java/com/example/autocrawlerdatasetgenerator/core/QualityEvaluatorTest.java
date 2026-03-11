package com.example.autocrawlerdatasetgenerator.core;

import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QualityEvaluatorTest {

    private final QualityEvaluator evaluator = new QualityEvaluator();

    @Test
    void assessShouldRejectWhenTextIsTooShort() {
        QualityEvaluator.QualityAssessment quality = evaluator.assess(
                "Review X",
                "texto curto",
                0,
                100,
                0.35d
        );

        assertFalse(quality.pass());
        assertEquals("LOW_TEXT_CHARS", quality.reason());
    }

    @Test
    void assessShouldFlagLowUniqueTextRatio() {
        String repetitive = "spam ".repeat(500);
        QualityEvaluator.QualityAssessment quality = evaluator.assess(
                "Review Y",
                repetitive,
                0,
                100,
                0.8d
        );

        assertFalse(quality.pass());
        assertEquals("LOW_UNIQUE_TEXT_RATIO", quality.reason());
    }

    @Test
    void assessShouldPassForGoodContent() {
        String richText = IntStream.range(0, 500)
                .mapToObj(i -> "token" + i)
                .collect(Collectors.joining(" "));

        QualityEvaluator.QualityAssessment quality = evaluator.assess(
                "Analise completa do modelo X",
                richText,
                2,
                100,
                0.35d
        );

        assertTrue(quality.pass());
        assertEquals("OK", quality.reason());
    }
}
