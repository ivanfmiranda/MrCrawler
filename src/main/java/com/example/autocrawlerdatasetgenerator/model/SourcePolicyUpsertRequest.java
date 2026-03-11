package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.NotBlank;

public class SourcePolicyUpsertRequest {
    @NotBlank
    private String host;
    private String sourceTermsUrl;
    private String sourceAttribution;
    private String tosUrl;
    private Boolean allowCrawl;
    private Boolean requireRobots;
    private String legalBasis;
    private String takedownStatus;
    private String notes;

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getSourceTermsUrl() {
        return sourceTermsUrl;
    }

    public void setSourceTermsUrl(String sourceTermsUrl) {
        this.sourceTermsUrl = sourceTermsUrl;
    }

    public String getSourceAttribution() {
        return sourceAttribution;
    }

    public void setSourceAttribution(String sourceAttribution) {
        this.sourceAttribution = sourceAttribution;
    }

    public String getTosUrl() {
        return tosUrl;
    }

    public void setTosUrl(String tosUrl) {
        this.tosUrl = tosUrl;
    }

    public Boolean getAllowCrawl() {
        return allowCrawl;
    }

    public void setAllowCrawl(Boolean allowCrawl) {
        this.allowCrawl = allowCrawl;
    }

    public Boolean getRequireRobots() {
        return requireRobots;
    }

    public void setRequireRobots(Boolean requireRobots) {
        this.requireRobots = requireRobots;
    }

    public String getLegalBasis() {
        return legalBasis;
    }

    public void setLegalBasis(String legalBasis) {
        this.legalBasis = legalBasis;
    }

    public String getTakedownStatus() {
        return takedownStatus;
    }

    public void setTakedownStatus(String takedownStatus) {
        this.takedownStatus = takedownStatus;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}
