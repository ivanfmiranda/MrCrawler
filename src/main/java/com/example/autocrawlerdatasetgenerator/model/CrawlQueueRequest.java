package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public class CrawlQueueRequest {
    @NotNull
    @Valid
    private CrawlRequest request;
    private String jobKey;
    private String tenantId;
    private Integer maxAttempts;
    private Integer timeoutSeconds;

    public CrawlRequest getRequest() {
        return request;
    }

    public void setRequest(CrawlRequest request) {
        this.request = request;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String getJobKey() {
        return jobKey;
    }

    public void setJobKey(String jobKey) {
        this.jobKey = jobKey;
    }

    public Integer getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(Integer maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Integer getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(Integer timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }
}
