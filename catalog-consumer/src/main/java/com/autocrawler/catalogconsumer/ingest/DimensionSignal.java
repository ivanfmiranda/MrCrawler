package com.autocrawler.catalogconsumer.ingest;

public class DimensionSignal {
    private Integer lengthMm;
    private Integer widthMm;
    private Integer heightMm;
    private Integer weightG;
    private String source;
    private Double confidence;

    public Integer getLengthMm() { return lengthMm; }
    public void setLengthMm(Integer lengthMm) { this.lengthMm = lengthMm; }
    public Integer getWidthMm() { return widthMm; }
    public void setWidthMm(Integer widthMm) { this.widthMm = widthMm; }
    public Integer getHeightMm() { return heightMm; }
    public void setHeightMm(Integer heightMm) { this.heightMm = heightMm; }
    public Integer getWeightG() { return weightG; }
    public void setWeightG(Integer weightG) { this.weightG = weightG; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public boolean isComplete() {
        return lengthMm != null && widthMm != null && heightMm != null && weightG != null;
    }
}
