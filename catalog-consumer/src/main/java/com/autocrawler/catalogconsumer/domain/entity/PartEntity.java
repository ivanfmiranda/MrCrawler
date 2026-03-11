package com.autocrawler.catalogconsumer.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "part", indexes = {
        @Index(name = "ix_part_brand", columnList = "brand"),
        @Index(name = "ix_part_category", columnList = "category"),
        @Index(name = "ix_part_ready_ml", columnList = "ready_ml")
})
public class PartEntity {
    @Id
    @Column(name = "id", length = 80)
    private String id;

    @Column(name = "canonical_name", nullable = false, length = 2000)
    private String canonicalName;

    @Column(name = "brand", length = 255)
    private String brand;

    @Column(name = "model", length = 255)
    private String model;

    @Column(name = "category", length = 255)
    private String category;

    @Column(name = "global_confidence", nullable = false)
    private double globalConfidence;

    @Column(name = "ready_ml", nullable = false)
    private boolean readyMl;

    @Column(name = "source_count", nullable = false)
    private int sourceCount;

    @Column(name = "last_import_run_id", nullable = false)
    private UUID lastImportRunId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getCanonicalName() {
        return canonicalName;
    }

    public void setCanonicalName(String canonicalName) {
        this.canonicalName = canonicalName;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public double getGlobalConfidence() {
        return globalConfidence;
    }

    public void setGlobalConfidence(double globalConfidence) {
        this.globalConfidence = globalConfidence;
    }

    public boolean isReadyMl() {
        return readyMl;
    }

    public void setReadyMl(boolean readyMl) {
        this.readyMl = readyMl;
    }

    public int getSourceCount() {
        return sourceCount;
    }

    public void setSourceCount(int sourceCount) {
        this.sourceCount = sourceCount;
    }

    public UUID getLastImportRunId() {
        return lastImportRunId;
    }

    public void setLastImportRunId(UUID lastImportRunId) {
        this.lastImportRunId = lastImportRunId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}

