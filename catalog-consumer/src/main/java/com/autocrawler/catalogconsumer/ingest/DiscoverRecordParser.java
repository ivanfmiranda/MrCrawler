package com.autocrawler.catalogconsumer.ingest;

import com.autocrawler.catalogconsumer.util.TextNormalizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.Iterator;

@Component
public class DiscoverRecordParser {
    private final ObjectMapper mapper;

    public DiscoverRecordParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public DiscoverRecord parseLine(String line) {
        if (line == null || line.isBlank()) {
            return null;
        }
        try {
            JsonNode root = mapper.readTree(line);
            if (root == null || !root.isObject()) {
                return null;
            }
            DiscoverRecord record = new DiscoverRecord();
            record.setSourceRecordId(text(root, "id"));
            record.setRunId(text(root, "runId"));
            record.setUrl(text(root, "url"));
            record.setTitle(text(root, "title"));
            record.setChunk(text(root, "chunk"));
            record.setContentType(text(root, "contentType"));
            record.setExtractionMode(text(root, "extractionMode"));
            if (root.has("qualityScore") && !root.path("qualityScore").isNull()) {
                record.setQualityScore(root.path("qualityScore").asDouble());
            }

            JsonNode signals = root.path("signals");
            appendStrings(record.getBrandMentions(), signals.path("brandMentions"));
            appendStrings(record.getBrandMentions(), signals.path("brandsDetected"));
            appendStrings(record.getVehicleBrands(), signals.path("vehicleBrands"));
            appendStrings(record.getYearsDetected(), signals.path("yearsDetected"));
            appendStrings(record.getModelsDetected(), signals.path("modelsDetected"));
            appendStrings(record.getPartKeywords(), signals.path("partKeywords"));
            appendStrings(record.getPartNumbersDetected(), signals.path("partNumbersDetected"));

            JsonNode codes = signals.path("codes");
            if (codes.isArray()) {
                for (JsonNode node : codes) {
                    CodeSignal codeSignal = new CodeSignal();
                    codeSignal.setType(text(node, "type"));
                    codeSignal.setValue(text(node, "value"));
                    codeSignal.setBrand(text(node, "brand"));
                    if (node.has("confidence") && !node.path("confidence").isNull()) {
                        codeSignal.setConfidence(node.path("confidence").asDouble());
                    }
                    codeSignal.setProvenance(text(node, "provenance"));
                    if (codeSignal.getValue() != null && !codeSignal.getValue().isBlank()) {
                        record.getCodes().add(codeSignal);
                    }
                }
            }

            JsonNode dimensions = signals.path("dimensions");
            if (dimensions != null && dimensions.isObject()) {
                DimensionSignal dim = new DimensionSignal();
                dim.setLengthMm(nullableInt(dimensions, "lengthMm"));
                dim.setWidthMm(nullableInt(dimensions, "widthMm"));
                dim.setHeightMm(nullableInt(dimensions, "heightMm"));
                dim.setWeightG(nullableInt(dimensions, "weightG"));
                dim.setSource(text(dimensions, "source"));
                if (dimensions.has("confidence") && !dimensions.path("confidence").isNull()) {
                    dim.setConfidence(dimensions.path("confidence").asDouble());
                }
                if (dim.getLengthMm() != null || dim.getWidthMm() != null || dim.getHeightMm() != null || dim.getWeightG() != null) {
                    record.setDimensions(dim);
                }
            }
            return record;
        } catch (Exception e) {
            return null;
        }
    }

    private static void appendStrings(java.util.List<String> target, JsonNode node) {
        if (node == null || !node.isArray()) {
            return;
        }
        Iterator<JsonNode> iterator = node.elements();
        while (iterator.hasNext()) {
            String value = TextNormalizer.compact(iterator.next().asText(""));
            if (!value.isBlank() && !target.contains(value)) {
                target.add(value);
            }
        }
    }

    private static String text(JsonNode node, String field) {
        if (node == null || field == null) {
            return "";
        }
        return TextNormalizer.compact(node.path(field).asText(""));
    }

    private static Integer nullableInt(JsonNode node, String field) {
        if (node == null || field == null || !node.has(field) || node.path(field).isNull()) {
            return null;
        }
        return node.path(field).asInt();
    }
}
