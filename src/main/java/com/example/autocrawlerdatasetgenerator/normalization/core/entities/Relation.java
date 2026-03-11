package com.example.autocrawlerdatasetgenerator.normalization.core.entities;

public class Relation {
    private final String fromEntityId;
    private final String toEntityId;
    private final String type;
    private final AttributeMap attributes;
    private final double confidence;

    public Relation(String fromEntityId, String toEntityId, String type, AttributeMap attributes, double confidence) {
        this.fromEntityId = normalize(fromEntityId);
        this.toEntityId = normalize(toEntityId);
        this.type = normalize(type);
        this.attributes = attributes == null ? AttributeMap.of() : attributes;
        this.confidence = Math.max(0d, Math.min(1d, confidence));
    }

    public String fromEntityId() {
        return fromEntityId;
    }

    public String getFromEntityId() {
        return fromEntityId();
    }

    public String toEntityId() {
        return toEntityId;
    }

    public String getToEntityId() {
        return toEntityId();
    }

    public String type() {
        return type;
    }

    public String getType() {
        return type();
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

    public Relation withRemappedIds(String from, String to) {
        return new Relation(from, to, type, attributes, confidence);
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim();
        return normalized.isBlank() ? "" : normalized;
    }
}
