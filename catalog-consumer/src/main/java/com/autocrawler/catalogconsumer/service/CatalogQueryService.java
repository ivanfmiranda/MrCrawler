package com.autocrawler.catalogconsumer.service;

import com.autocrawler.catalogconsumer.domain.entity.PartEntity;
import com.autocrawler.catalogconsumer.dto.MetricsDto;
import com.autocrawler.catalogconsumer.dto.PartDto;
import com.autocrawler.catalogconsumer.dto.PartEvidenceDto;
import com.autocrawler.catalogconsumer.repository.GateResultRepository;
import com.autocrawler.catalogconsumer.repository.PartCodeRepository;
import com.autocrawler.catalogconsumer.repository.PartDimensionRepository;
import com.autocrawler.catalogconsumer.repository.PartRepository;
import com.autocrawler.catalogconsumer.repository.SourceEvidenceRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CatalogQueryService {
    private final PartRepository partRepository;
    private final PartCodeRepository partCodeRepository;
    private final PartDimensionRepository partDimensionRepository;
    private final SourceEvidenceRepository sourceEvidenceRepository;
    private final GateResultRepository gateResultRepository;
    private final ObjectMapper objectMapper;

    public CatalogQueryService(
            PartRepository partRepository,
            PartCodeRepository partCodeRepository,
            PartDimensionRepository partDimensionRepository,
            SourceEvidenceRepository sourceEvidenceRepository,
            GateResultRepository gateResultRepository,
            ObjectMapper objectMapper
    ) {
        this.partRepository = partRepository;
        this.partCodeRepository = partCodeRepository;
        this.partDimensionRepository = partDimensionRepository;
        this.sourceEvidenceRepository = sourceEvidenceRepository;
        this.gateResultRepository = gateResultRepository;
        this.objectMapper = objectMapper;
    }

    public List<PartDto> searchParts(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        return partRepository.search(query == null ? "" : query, PageRequest.of(0, safeLimit)).stream()
                .map(this::toPartDto)
                .toList();
    }

    public PartDto getPart(String id) {
        return partRepository.findById(id).map(this::toPartDto).orElse(null);
    }

    public List<PartEvidenceDto> getEvidence(String partId) {
        return sourceEvidenceRepository.findByPartIdOrderByCreatedAtDesc(partId).stream()
                .map(e -> new PartEvidenceDto(
                        e.getAttributeName(),
                        e.getAttributeValue(),
                        e.getSourceUrl(),
                        e.getProvenance(),
                        e.getConfidence(),
                        e.getCreatedAt()
                ))
                .toList();
    }

    public MetricsDto latestMetrics() {
        return gateResultRepository.findTopByOrderByCreatedAtDesc()
                .map(gate -> new MetricsDto(
                        gate.getTotalParts(),
                        gate.getPassedParts(),
                        gate.getFailedParts(),
                        gate.getCompleteDimensionsRate(),
                        gate.getUsefulCodeRate(),
                        gate.getProductReadyRate(),
                        parseReasons(gate.getTopReasonsJson())
                ))
                .orElse(new MetricsDto(0, 0, 0, 0.0, 0.0, 0.0, Map.of()));
    }

    private PartDto toPartDto(PartEntity part) {
        List<PartDto.CodeDto> codes = partCodeRepository.findByPartId(part.getId()).stream()
                .map(code -> new PartDto.CodeDto(
                        code.getType().name(),
                        code.getNormalizedValue(),
                        code.getBrand(),
                        code.getConfidence(),
                        code.getProvenance()
                ))
                .toList();
        PartDto.DimensionDto dimension = partDimensionRepository.findByPartId(part.getId())
                .map(dim -> new PartDto.DimensionDto(
                        dim.getLengthMm(),
                        dim.getWidthMm(),
                        dim.getHeightMm(),
                        dim.getWeightG(),
                        dim.getSource(),
                        dim.getConfidence()
                ))
                .orElse(null);
        return new PartDto(
                part.getId(),
                part.getCanonicalName(),
                part.getBrand(),
                part.getModel(),
                part.getCategory(),
                part.getGlobalConfidence(),
                part.isReadyMl(),
                part.getSourceCount(),
                codes,
                dimension
        );
    }

    private Map<String, Long> parseReasons(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Long> parsed = objectMapper.readValue(json, new TypeReference<>() {
            });
            return new LinkedHashMap<>(parsed);
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }
}
