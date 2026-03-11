package com.autocrawler.catalogconsumer.service.model;

import com.autocrawler.catalogconsumer.domain.enums.GateTarget;

import java.util.List;
import java.util.Map;

public record GateEvaluationResult(
        GateTarget target,
        long totalParts,
        long passedParts,
        long failedParts,
        double completeDimensionsRate,
        double usefulCodeRate,
        double productReadyRate,
        Map<String, Long> topReasons,
        Map<String, List<String>> samples,
        List<String> passedPartIds
) {
}
