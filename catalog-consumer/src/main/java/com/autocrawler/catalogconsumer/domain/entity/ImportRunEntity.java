package com.autocrawler.catalogconsumer.domain.entity;

import com.autocrawler.catalogconsumer.domain.enums.ImportRunStatus;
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
@Table(name = "import_run", indexes = {
        @Index(name = "ix_import_run_started_at", columnList = "started_at"),
        @Index(name = "ix_import_run_status", columnList = "status")
})
public class ImportRunEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "dataset_version_id", nullable = false)
    private UUID datasetVersionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ImportRunStatus status;

    @Column(name = "input_path", nullable = false, length = 1024)
    private String inputPath;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "lines_read", nullable = false)
    private long linesRead;

    @Column(name = "records_parsed", nullable = false)
    private long recordsParsed;

    @Column(name = "records_rejected", nullable = false)
    private long recordsRejected;

    @Column(name = "canonical_parts", nullable = false)
    private long canonicalParts;

    @Column(name = "rows_out_all", nullable = false)
    private long rowsOutAll;

    @Column(name = "rows_out_ready", nullable = false)
    private long rowsOutReady;

    @Column(name = "report_json", columnDefinition = "text")
    private String reportJson;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    public UUID getId() {
        return id;
    }

    public UUID getDatasetVersionId() {
        return datasetVersionId;
    }

    public void setDatasetVersionId(UUID datasetVersionId) {
        this.datasetVersionId = datasetVersionId;
    }

    public ImportRunStatus getStatus() {
        return status;
    }

    public void setStatus(ImportRunStatus status) {
        this.status = status;
    }

    public String getInputPath() {
        return inputPath;
    }

    public void setInputPath(String inputPath) {
        this.inputPath = inputPath;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(Instant endedAt) {
        this.endedAt = endedAt;
    }

    public long getLinesRead() {
        return linesRead;
    }

    public void setLinesRead(long linesRead) {
        this.linesRead = linesRead;
    }

    public long getRecordsParsed() {
        return recordsParsed;
    }

    public void setRecordsParsed(long recordsParsed) {
        this.recordsParsed = recordsParsed;
    }

    public long getRecordsRejected() {
        return recordsRejected;
    }

    public void setRecordsRejected(long recordsRejected) {
        this.recordsRejected = recordsRejected;
    }

    public long getCanonicalParts() {
        return canonicalParts;
    }

    public void setCanonicalParts(long canonicalParts) {
        this.canonicalParts = canonicalParts;
    }

    public long getRowsOutAll() {
        return rowsOutAll;
    }

    public void setRowsOutAll(long rowsOutAll) {
        this.rowsOutAll = rowsOutAll;
    }

    public long getRowsOutReady() {
        return rowsOutReady;
    }

    public void setRowsOutReady(long rowsOutReady) {
        this.rowsOutReady = rowsOutReady;
    }

    public String getReportJson() {
        return reportJson;
    }

    public void setReportJson(String reportJson) {
        this.reportJson = reportJson;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }
}

