package com.autocrawler.catalogconsumer.domain.entity;

import com.autocrawler.catalogconsumer.domain.enums.CodeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

@Entity
@Table(name = "part_code", indexes = {
        @Index(name = "ix_part_code_part", columnList = "part_id"),
        @Index(name = "ix_part_code_norm_value", columnList = "normalized_value")
}, uniqueConstraints = {
        @UniqueConstraint(name = "ux_part_code_key", columnNames = {"part_id", "type", "normalized_value"})
})
public class PartCodeEntity {
    @Id
    @Column(name = "id", length = 80)
    private String id;

    @Column(name = "part_id", nullable = false, length = 80)
    private String partId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 64)
    private CodeType type;

    @Column(name = "raw_value", nullable = false, length = 255)
    private String rawValue;

    @Column(name = "normalized_value", nullable = false, length = 255)
    private String normalizedValue;

    @Column(name = "brand", length = 255)
    private String brand;

    @Column(name = "confidence", nullable = false)
    private double confidence;

    @Column(name = "provenance", length = 512)
    private String provenance;

    @Column(name = "source_count", nullable = false)
    private int sourceCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getPartId() {
        return partId;
    }

    public void setPartId(String partId) {
        this.partId = partId;
    }

    public CodeType getType() {
        return type;
    }

    public void setType(CodeType type) {
        this.type = type;
    }

    public String getRawValue() {
        return rawValue;
    }

    public void setRawValue(String rawValue) {
        this.rawValue = rawValue;
    }

    public String getNormalizedValue() {
        return normalizedValue;
    }

    public void setNormalizedValue(String normalizedValue) {
        this.normalizedValue = normalizedValue;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public double getConfidence() {
        return confidence;
    }

    public void setConfidence(double confidence) {
        this.confidence = confidence;
    }

    public String getProvenance() {
        return provenance;
    }

    public void setProvenance(String provenance) {
        this.provenance = provenance;
    }

    public int getSourceCount() {
        return sourceCount;
    }

    public void setSourceCount(int sourceCount) {
        this.sourceCount = sourceCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}

