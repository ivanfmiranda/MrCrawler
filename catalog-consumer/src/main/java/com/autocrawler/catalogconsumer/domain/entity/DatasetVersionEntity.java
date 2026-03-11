package com.autocrawler.catalogconsumer.domain.entity;

import com.autocrawler.catalogconsumer.domain.enums.DatasetMode;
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
@Table(name = "dataset_version", indexes = {
        @Index(name = "ix_dataset_version_name_ver", columnList = "dataset_name,dataset_version")
}, uniqueConstraints = {
        @UniqueConstraint(name = "ux_dataset_version_name_ver_mode", columnNames = {"dataset_name", "dataset_version", "mode"})
})
public class DatasetVersionEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "dataset_name", nullable = false, length = 255)
    private String datasetName;

    @Column(name = "dataset_version", nullable = false)
    private int datasetVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 32)
    private DatasetMode mode;

    @Column(name = "source_path", nullable = false, length = 1024)
    private String sourcePath;

    @Column(name = "source_hash", nullable = false, length = 128)
    private String sourceHash;

    @Column(name = "lineage_json", columnDefinition = "text")
    private String lineageJson;

    @Column(name = "imported_at", nullable = false)
    private Instant importedAt;

    public UUID getId() {
        return id;
    }

    public String getDatasetName() {
        return datasetName;
    }

    public void setDatasetName(String datasetName) {
        this.datasetName = datasetName;
    }

    public int getDatasetVersion() {
        return datasetVersion;
    }

    public void setDatasetVersion(int datasetVersion) {
        this.datasetVersion = datasetVersion;
    }

    public DatasetMode getMode() {
        return mode;
    }

    public void setMode(DatasetMode mode) {
        this.mode = mode;
    }

    public String getSourcePath() {
        return sourcePath;
    }

    public void setSourcePath(String sourcePath) {
        this.sourcePath = sourcePath;
    }

    public String getSourceHash() {
        return sourceHash;
    }

    public void setSourceHash(String sourceHash) {
        this.sourceHash = sourceHash;
    }

    public String getLineageJson() {
        return lineageJson;
    }

    public void setLineageJson(String lineageJson) {
        this.lineageJson = lineageJson;
    }

    public Instant getImportedAt() {
        return importedAt;
    }

    public void setImportedAt(Instant importedAt) {
        this.importedAt = importedAt;
    }
}

