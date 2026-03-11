package com.autocrawler.catalogconsumer.domain.entity;

import com.autocrawler.catalogconsumer.domain.enums.MergeDecisionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "merge_decision", indexes = {
        @Index(name = "ix_merge_decision_import_run", columnList = "import_run_id"),
        @Index(name = "ix_merge_decision_part", columnList = "part_id")
})
public class MergeDecisionEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "import_run_id", nullable = false)
    private UUID importRunId;

    @Column(name = "source_record_id", length = 128)
    private String sourceRecordId;

    @Column(name = "merge_key", nullable = false, length = 512)
    private String mergeKey;

    @Column(name = "part_id", nullable = false, length = 80)
    private String partId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision_type", nullable = false, length = 32)
    private MergeDecisionType decisionType;

    @Column(name = "reason", length = 512)
    private String reason;

    @Column(name = "confidence", nullable = false)
    private double confidence;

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

    public String getSourceRecordId() {
        return sourceRecordId;
    }

    public void setSourceRecordId(String sourceRecordId) {
        this.sourceRecordId = sourceRecordId;
    }

    public String getMergeKey() {
        return mergeKey;
    }

    public void setMergeKey(String mergeKey) {
        this.mergeKey = mergeKey;
    }

    public String getPartId() {
        return partId;
    }

    public void setPartId(String partId) {
        this.partId = partId;
    }

    public MergeDecisionType getDecisionType() {
        return decisionType;
    }

    public void setDecisionType(MergeDecisionType decisionType) {
        this.decisionType = decisionType;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public double getConfidence() {
        return confidence;
    }

    public void setConfidence(double confidence) {
        this.confidence = confidence;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}

