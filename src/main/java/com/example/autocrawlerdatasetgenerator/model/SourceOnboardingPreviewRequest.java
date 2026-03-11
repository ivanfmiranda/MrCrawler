package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.NotBlank;

public class SourceOnboardingPreviewRequest {
    @NotBlank
    private String host;
    private String tenantId;
    private Integer requestedMaxPagesPerHost;
    private Integer requestedDelayMs;
    private Integer requestedMaxRunningPerTenant;
    private Boolean allowCrawl;
    private Boolean requireRobots;
    private String sourceTermsUrl;
    private String sourceAttribution;
    private String tosUrl;
    private String legalBasis;

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public Integer getRequestedMaxPagesPerHost() {
        return requestedMaxPagesPerHost;
    }

    public void setRequestedMaxPagesPerHost(Integer requestedMaxPagesPerHost) {
        this.requestedMaxPagesPerHost = requestedMaxPagesPerHost;
    }

    public Integer getRequestedDelayMs() {
        return requestedDelayMs;
    }

    public void setRequestedDelayMs(Integer requestedDelayMs) {
        this.requestedDelayMs = requestedDelayMs;
    }

    public Integer getRequestedMaxRunningPerTenant() {
        return requestedMaxRunningPerTenant;
    }

    public void setRequestedMaxRunningPerTenant(Integer requestedMaxRunningPerTenant) {
        this.requestedMaxRunningPerTenant = requestedMaxRunningPerTenant;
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

    public String getLegalBasis() {
        return legalBasis;
    }

    public void setLegalBasis(String legalBasis) {
        this.legalBasis = legalBasis;
    }
}
