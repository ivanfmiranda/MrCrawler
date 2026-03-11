package com.autocrawler.catalogconsumer.dto;

import java.util.Map;

public record MetricsDto(
        long totalParts,
        long passedParts,
        long failedParts,
        double completeDimensionsRate,
        double usefulCodeRate,
        double productReadyRate,
        Map<String, Long> topReasons
) {
}
