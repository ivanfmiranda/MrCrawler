package com.autocrawler.catalogconsumer.dto;

import java.util.List;

public record PartDto(
        String id,
        String canonicalName,
        String brand,
        String model,
        String category,
        double globalConfidence,
        boolean readyMl,
        int sourceCount,
        List<CodeDto> codes,
        DimensionDto dimensions
) {
    public record CodeDto(String type, String value, String brand, double confidence, String provenance) {
    }

    public record DimensionDto(Integer lengthMm, Integer widthMm, Integer heightMm, Integer weightG, String source, double confidence) {
    }
}
