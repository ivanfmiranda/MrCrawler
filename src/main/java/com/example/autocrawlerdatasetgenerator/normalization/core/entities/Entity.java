package com.example.autocrawlerdatasetgenerator.normalization.core.entities;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class Entity {
    private String id;
    private final String type;
    private final EntityProvenance provenance;
    private final AttributeMap attributes;
    private final Map<String, Double> attributeConfidence = new LinkedHashMap<>();
    private double confidence;

    public Entity(String id, String type, EntityProvenance provenance, AttributeMap attributes, double confidence) {
        this.id = normalizeId(id);
        this.type = normalizeType(type);
        this.provenance = provenance == null ? EntityProvenance.of("", "", "", "") : provenance;
        this.attributes = attributes == null ? AttributeMap.of() : attributes;
        this.confidence = clamp01(confidence);
    }

    public static Entity of(String type, String sourceUrl, String extractorId) {
        return new Entity(
                UUID.randomUUID().toString(),
                type,
                EntityProvenance.of("", sourceUrl, "", extractorId),
                AttributeMap.of(),
                0.5d
        );
    }

    public static Entity of(String type, EntityProvenance provenance) {
        return new Entity(UUID.randomUUID().toString(), type, provenance, AttributeMap.of(), 0.5d);
    }

    public String id() {
        return id;
    }

    public String getId() {
        return id();
    }

    public void setId(String id) {
        this.id = normalizeId(id);
    }

    public String type() {
        return type;
    }

    public String getType() {
        return type();
    }

    public EntityProvenance provenance() {
        return provenance;
    }

    public EntityProvenance getProvenance() {
        return provenance();
    }

    public AttributeMap attributes() {
        return attributes;
    }

    public AttributeMap getAttributes() {
        return attributes();
    }

    public double confidence() {
        return confidence;
    }

    public double getConfidence() {
        return confidence();
    }

    public void setConfidence(double confidence) {
        this.confidence = clamp01(confidence);
    }

    public Entity setAttributeConfidence(String attributeName, double confidence) {
        if (attributeName == null || attributeName.isBlank()) {
            return this;
        }
        attributeConfidence.put(attributeName.trim(), clamp01(confidence));
        return this;
    }

    public Map<String, Double> attributeConfidence() {
        return Map.copyOf(attributeConfidence);
    }

    public Map<String, Double> getAttributeConfidence() {
        return attributeConfidence();
    }

    public String stableKey() {
        return sha256(canonicalText());
    }

    public String canonicalText() {
        List<Map.Entry<String, Object>> entries = new ArrayList<>(attributes.asMap().entrySet());
        entries.sort(Comparator.comparing(Map.Entry::getKey));
        StringBuilder sb = new StringBuilder(type.toLowerCase(Locale.ROOT));
        for (Map.Entry<String, Object> entry : entries) {
            if (entry.getValue() == null) {
                continue;
            }
            sb.append('|')
                    .append(entry.getKey().toLowerCase(Locale.ROOT))
                    .append('=')
                    .append(entry.getValue().toString().trim().toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    private static String normalizeId(String value) {
        String normalized = normalizeOptional(value);
        return normalized == null ? UUID.randomUUID().toString() : normalized;
    }

    private static String normalizeType(String value) {
        String normalized = normalizeOptional(value);
        return normalized == null ? "Unknown" : normalized;
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isBlank() ? null : normalized;
    }

    private static double clamp01(double value) {
        return Math.max(0d, Math.min(1d, value));
    }

    private static String sha256(String value) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((value == null ? "" : value).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return UUID.nameUUIDFromBytes((value == null ? "" : value).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        }
    }
}
