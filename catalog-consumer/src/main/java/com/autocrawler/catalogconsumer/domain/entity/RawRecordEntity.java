package com.autocrawler.catalogconsumer.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "raw_record", indexes = {
        @Index(name = "ix_raw_record_import_run", columnList = "import_run_id"),
        @Index(name = "ix_raw_record_merge_key", columnList = "merge_key")
})
public class RawRecordEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "import_run_id", nullable = false)
    private UUID importRunId;

    @Column(name = "source_record_id", length = 128)
    private String sourceRecordId;

    @Column(name = "url", length = 1024)
    private String url;

    @Column(name = "title", length = 2000)
    private String title;

    @Column(name = "chunk_preview", length = 2000)
    private String chunkPreview;

    @Column(name = "content_type", length = 64)
    private String contentType;

    @Column(name = "quality_score")
    private Double qualityScore;

    @Column(name = "merge_key", length = 512)
    private String mergeKey;

    @Column(name = "normalized_title", length = 1024)
    private String normalizedTitle;

    @Column(name = "signals_json", columnDefinition = "text")
    private String signalsJson;

    @Column(name = "has_useful_code", nullable = false)
    private boolean hasUsefulCode;

    @Column(name = "has_complete_dimensions", nullable = false)
    private boolean hasCompleteDimensions;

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

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getChunkPreview() {
        return chunkPreview;
    }

    public void setChunkPreview(String chunkPreview) {
        this.chunkPreview = chunkPreview;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public Double getQualityScore() {
        return qualityScore;
    }

    public void setQualityScore(Double qualityScore) {
        this.qualityScore = qualityScore;
    }

    public String getMergeKey() {
        return mergeKey;
    }

    public void setMergeKey(String mergeKey) {
        this.mergeKey = mergeKey;
    }

    public String getNormalizedTitle() {
        return normalizedTitle;
    }

    public void setNormalizedTitle(String normalizedTitle) {
        this.normalizedTitle = normalizedTitle;
    }

    public String getSignalsJson() {
        return signalsJson;
    }

    public void setSignalsJson(String signalsJson) {
        this.signalsJson = signalsJson;
    }

    public boolean isHasUsefulCode() {
        return hasUsefulCode;
    }

    public void setHasUsefulCode(boolean hasUsefulCode) {
        this.hasUsefulCode = hasUsefulCode;
    }

    public boolean isHasCompleteDimensions() {
        return hasCompleteDimensions;
    }

    public void setHasCompleteDimensions(boolean hasCompleteDimensions) {
        this.hasCompleteDimensions = hasCompleteDimensions;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}

