package com.autocrawler.catalogconsumer.dto;

import com.autocrawler.catalogconsumer.domain.enums.DatasetMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public class ImportRequestDto {
    @NotBlank
    private String inputPath;

    @NotBlank
    private String datasetName;

    @Min(1)
    private int datasetVersion;

    private DatasetMode mode = DatasetMode.DISCOVER;

    private boolean persistRawRecords = true;

    private String target = "marketplace-ml";

    @Min(0)
    @Max(2_000_000)
    private int sampleLimit = 0;

    public String getInputPath() { return inputPath; }
    public void setInputPath(String inputPath) { this.inputPath = inputPath; }
    public String getDatasetName() { return datasetName; }
    public void setDatasetName(String datasetName) { this.datasetName = datasetName; }
    public int getDatasetVersion() { return datasetVersion; }
    public void setDatasetVersion(int datasetVersion) { this.datasetVersion = datasetVersion; }
    public DatasetMode getMode() { return mode; }
    public void setMode(DatasetMode mode) { this.mode = mode; }
    public boolean isPersistRawRecords() { return persistRawRecords; }
    public void setPersistRawRecords(boolean persistRawRecords) { this.persistRawRecords = persistRawRecords; }
    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }
    public int getSampleLimit() { return sampleLimit; }
    public void setSampleLimit(int sampleLimit) { this.sampleLimit = sampleLimit; }
}
