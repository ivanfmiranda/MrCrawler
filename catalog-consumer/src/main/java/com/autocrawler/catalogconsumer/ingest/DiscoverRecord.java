package com.autocrawler.catalogconsumer.ingest;

import java.util.ArrayList;
import java.util.List;

public class DiscoverRecord {
    private String sourceRecordId;
    private String runId;
    private String url;
    private String title;
    private String chunk;
    private String contentType;
    private String extractionMode;
    private Double qualityScore;
    private final List<String> brandMentions = new ArrayList<>();
    private final List<String> vehicleBrands = new ArrayList<>();
    private final List<String> yearsDetected = new ArrayList<>();
    private final List<String> modelsDetected = new ArrayList<>();
    private final List<String> partKeywords = new ArrayList<>();
    private final List<String> partNumbersDetected = new ArrayList<>();
    private final List<CodeSignal> codes = new ArrayList<>();
    private DimensionSignal dimensions;

    public String getSourceRecordId() { return sourceRecordId; }
    public void setSourceRecordId(String sourceRecordId) { this.sourceRecordId = sourceRecordId; }
    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getChunk() { return chunk; }
    public void setChunk(String chunk) { this.chunk = chunk; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public String getExtractionMode() { return extractionMode; }
    public void setExtractionMode(String extractionMode) { this.extractionMode = extractionMode; }
    public Double getQualityScore() { return qualityScore; }
    public void setQualityScore(Double qualityScore) { this.qualityScore = qualityScore; }
    public List<String> getBrandMentions() { return brandMentions; }
    public List<String> getVehicleBrands() { return vehicleBrands; }
    public List<String> getYearsDetected() { return yearsDetected; }
    public List<String> getModelsDetected() { return modelsDetected; }
    public List<String> getPartKeywords() { return partKeywords; }
    public List<String> getPartNumbersDetected() { return partNumbersDetected; }
    public List<CodeSignal> getCodes() { return codes; }
    public DimensionSignal getDimensions() { return dimensions; }
    public void setDimensions(DimensionSignal dimensions) { this.dimensions = dimensions; }
}
