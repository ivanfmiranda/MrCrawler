package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public class PortalExportRequest {
    @NotBlank
    private String keyId;
    @NotBlank
    private String datasetName;
    @Positive
    private int datasetVersion;
    private String format = "jsonl";
    private boolean force;

    public String getKeyId() {
        return keyId;
    }

    public void setKeyId(String keyId) {
        this.keyId = keyId;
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

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public boolean isForce() {
        return force;
    }

    public void setForce(boolean force) {
        this.force = force;
    }
}
