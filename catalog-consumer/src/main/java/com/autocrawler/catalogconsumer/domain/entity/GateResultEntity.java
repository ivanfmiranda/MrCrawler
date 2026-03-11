package com.autocrawler.catalogconsumer.domain.entity;

import com.autocrawler.catalogconsumer.domain.enums.GateTarget;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "gate_result", indexes = {
        @Index(name = "ix_gate_result_import_run", columnList = "import_run_id"),
        @Index(name = "ix_gate_result_created_at", columnList = "created_at")
}, uniqueConstraints = {
        @UniqueConstraint(name = "ux_gate_result_import_target", columnNames = {"import_run_id", "target"})
})
public class GateResultEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "import_run_id", nullable = false)
    private UUID importRunId;

    @Enumerated(EnumType.STRING)
    @Column(name = "target", nullable = false, length = 64)
    private GateTarget target;

    @Column(name = "total_parts", nullable = false)
    private long totalParts;

    @Column(name = "passed_parts", nullable = false)
    private long passedParts;

    @Column(name = "failed_parts", nullable = false)
    private long failedParts;

    @Column(name = "complete_dimensions_rate", nullable = false)
    private double completeDimensionsRate;

    @Column(name = "useful_code_rate", nullable = false)
    private double usefulCodeRate;

    @Column(name = "product_ready_rate", nullable = false)
    private double productReadyRate;

    @Column(name = "top_reasons_json", columnDefinition = "text")
    private String topReasonsJson;

    @Column(name = "samples_json", columnDefinition = "text")
    private String samplesJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getImportRunId() {
        return importRunId;
    }

    public void setImportRunId(UUID importRunId) {
        this.importRunId = importRunId;
    }

    public GateTarget getTarget() {
        return target;
    }

    public void setTarget(GateTarget target) {
        this.target = target;
    }

    public long getTotalParts() {
        return totalParts;
    }

    public void setTotalParts(long totalParts) {
        this.totalParts = totalParts;
    }

    public long getPassedParts() {
        return passedParts;
    }

    public void setPassedParts(long passedParts) {
        this.passedParts = passedParts;
    }

    public long getFailedParts() {
        return failedParts;
    }

    public void setFailedParts(long failedParts) {
        this.failedParts = failedParts;
    }

    public double getCompleteDimensionsRate() {
        return completeDimensionsRate;
    }

    public void setCompleteDimensionsRate(double completeDimensionsRate) {
        this.completeDimensionsRate = completeDimensionsRate;
    }

    public double getUsefulCodeRate() {
        return usefulCodeRate;
    }

    public void setUsefulCodeRate(double usefulCodeRate) {
        this.usefulCodeRate = usefulCodeRate;
    }

    public double getProductReadyRate() {
        return productReadyRate;
    }

    public void setProductReadyRate(double productReadyRate) {
        this.productReadyRate = productReadyRate;
    }

    public String getTopReasonsJson() {
        return topReasonsJson;
    }

    public void setTopReasonsJson(String topReasonsJson) {
        this.topReasonsJson = topReasonsJson;
    }

    public String getSamplesJson() {
        return samplesJson;
    }

    public void setSamplesJson(String samplesJson) {
        this.samplesJson = samplesJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}

