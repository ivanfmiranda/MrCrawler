package com.autocrawler.catalogconsumer.service;

import com.autocrawler.catalogconsumer.config.CatalogImportProperties;
import com.autocrawler.catalogconsumer.domain.entity.DatasetVersionEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartCodeEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartDimensionEntity;
import com.autocrawler.catalogconsumer.domain.entity.PartEntity;
import com.autocrawler.catalogconsumer.domain.entity.VehicleCompatibilityEntity;
import com.autocrawler.catalogconsumer.repository.PartCodeRepository;
import com.autocrawler.catalogconsumer.repository.PartDimensionRepository;
import com.autocrawler.catalogconsumer.repository.VehicleCompatibilityRepository;
import com.autocrawler.catalogconsumer.service.model.ExportResult;
import com.autocrawler.catalogconsumer.service.model.GateEvaluationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
public class CatalogExportService {
    private final CatalogImportProperties importProperties;
    private final PartCodeRepository partCodeRepository;
    private final PartDimensionRepository partDimensionRepository;
    private final VehicleCompatibilityRepository vehicleCompatibilityRepository;
    private final ObjectMapper objectMapper;

    public CatalogExportService(
            CatalogImportProperties importProperties,
            PartCodeRepository partCodeRepository,
            PartDimensionRepository partDimensionRepository,
            VehicleCompatibilityRepository vehicleCompatibilityRepository,
            ObjectMapper objectMapper
    ) {
        this.importProperties = importProperties;
        this.partCodeRepository = partCodeRepository;
        this.partDimensionRepository = partDimensionRepository;
        this.vehicleCompatibilityRepository = vehicleCompatibilityRepository;
        this.objectMapper = objectMapper;
    }

    public ExportResult export(
            DatasetVersionEntity datasetVersion,
            List<PartEntity> parts,
            GateEvaluationResult gateResult
    ) {
        try {
            List<PartEntity> orderedParts = new ArrayList<>(parts);
            orderedParts.sort(Comparator.comparing(PartEntity::getId));
            List<String> partIds = orderedParts.stream().map(PartEntity::getId).toList();
            Map<String, List<PartCodeEntity>> codesByPart = new LinkedHashMap<>();
            for (PartCodeEntity code : partCodeRepository.findByPartIdIn(partIds)) {
                codesByPart.computeIfAbsent(code.getPartId(), ignored -> new ArrayList<>()).add(code);
            }
            Map<String, PartDimensionEntity> dimensionByPart = new LinkedHashMap<>();
            for (PartDimensionEntity dimension : partDimensionRepository.findByPartIdIn(partIds)) {
                dimensionByPart.put(dimension.getPartId(), dimension);
            }
            Map<String, List<VehicleCompatibilityEntity>> compatByPart = new LinkedHashMap<>();
            for (String partId : partIds) {
                compatByPart.put(partId, vehicleCompatibilityRepository.findByPartId(partId));
            }

            Path baseDir = Path.of(importProperties.getExportsDir(), datasetVersion.getDatasetName(), versionFolder(datasetVersion.getDatasetVersion()));
            Files.createDirectories(baseDir);

            String mode = datasetVersion.getMode().name().toLowerCase();
            Path allPath = baseDir.resolve("dataset-v" + versionNumber(datasetVersion.getDatasetVersion()) + "." + mode + ".all.jsonl");
            Path readyPath = baseDir.resolve("dataset-v" + versionNumber(datasetVersion.getDatasetVersion()) + "." + mode + ".ready.marketplace-ml.jsonl");
            LinkedHashSet<String> passedSet = new LinkedHashSet<>(gateResult.passedPartIds());

            long allCount = writePartsFile(allPath, orderedParts, codesByPart, dimensionByPart, compatByPart, null);
            long readyCount = writePartsFile(readyPath, orderedParts, codesByPart, dimensionByPart, compatByPart, passedSet);
            return new ExportResult(allPath.toString(), readyPath.toString(), allCount, readyCount);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to export catalog JSONL files", e);
        }
    }

    private long writePartsFile(
            Path path,
            List<PartEntity> orderedParts,
            Map<String, List<PartCodeEntity>> codesByPart,
            Map<String, PartDimensionEntity> dimensionByPart,
            Map<String, List<VehicleCompatibilityEntity>> compatByPart,
            LinkedHashSet<String> allowedPartIds
    ) throws Exception {
        long count = 0L;
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            for (PartEntity part : orderedParts) {
                if (allowedPartIds != null && !allowedPartIds.contains(part.getId())) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", part.getId());
                row.put("canonicalName", part.getCanonicalName());
                row.put("brand", part.getBrand());
                row.put("model", part.getModel());
                row.put("category", part.getCategory());
                row.put("globalConfidence", part.getGlobalConfidence());
                row.put("readyMl", part.isReadyMl());
                row.put("sourceCount", part.getSourceCount());
                row.put("codes", mapCodes(codesByPart.getOrDefault(part.getId(), List.of())));
                row.put("dimensions", mapDimension(dimensionByPart.get(part.getId())));
                row.put("vehicleCompatibility", mapCompat(compatByPart.getOrDefault(part.getId(), List.of())));
                writer.write(objectMapper.writeValueAsString(row));
                writer.newLine();
                count++;
            }
        }
        return count;
    }

    private List<Map<String, Object>> mapCodes(List<PartCodeEntity> entities) {
        List<Map<String, Object>> list = new ArrayList<>();
        entities.stream()
                .sorted(Comparator.comparing((PartCodeEntity code) -> code.getType().name()).thenComparing(PartCodeEntity::getNormalizedValue))
                .forEach(code -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("type", code.getType().name());
                    row.put("rawValue", code.getRawValue());
                    row.put("normalizedValue", code.getNormalizedValue());
                    row.put("brand", code.getBrand());
                    row.put("confidence", code.getConfidence());
                    row.put("provenance", code.getProvenance());
                    list.add(row);
                });
        return list;
    }

    private Map<String, Object> mapDimension(PartDimensionEntity dimension) {
        if (dimension == null) {
            return null;
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("lengthMm", dimension.getLengthMm());
        row.put("widthMm", dimension.getWidthMm());
        row.put("heightMm", dimension.getHeightMm());
        row.put("weightG", dimension.getWeightG());
        row.put("source", dimension.getSource());
        row.put("confidence", dimension.getConfidence());
        return row;
    }

    private List<Map<String, Object>> mapCompat(List<VehicleCompatibilityEntity> entities) {
        List<Map<String, Object>> list = new ArrayList<>();
        entities.stream()
                .sorted(Comparator.comparing(VehicleCompatibilityEntity::getId))
                .forEach(entity -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("make", entity.getMake());
                    row.put("model", entity.getModel());
                    row.put("yearStart", entity.getYearStart());
                    row.put("yearEnd", entity.getYearEnd());
                    row.put("engine", entity.getEngine());
                    row.put("confidence", entity.getConfidence());
                    list.add(row);
                });
        return list;
    }

    private String versionFolder(int version) {
        return "v" + versionNumber(version);
    }

    private String versionNumber(int version) {
        return String.format("%04d", Math.max(0, version));
    }
}
