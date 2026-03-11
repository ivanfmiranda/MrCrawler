package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.NotBlank;

public class ApiKeyCreateRequest {
    @NotBlank
    private String owner;
    private String name;
    private String customerId;
    private String tenantId;
    private String plan;
    private Integer dailyRequestQuota;
    private Integer dailySearchQuota;
    private Integer dailyExportQuota;
    private Long bytesOutPerDay;
    private Integer concurrentRequests;
    private Integer requestsPerMinute;
    private Integer burstCapacity;
    private Integer maxResultsPerRequest;
    private Boolean exportAllowed;

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public String getPlan() {
        return plan;
    }

    public void setPlan(String plan) {
        this.plan = plan;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public Integer getDailyRequestQuota() {
        return dailyRequestQuota;
    }

    public void setDailyRequestQuota(Integer dailyRequestQuota) {
        this.dailyRequestQuota = dailyRequestQuota;
    }

    public Integer getDailySearchQuota() {
        return dailySearchQuota;
    }

    public void setDailySearchQuota(Integer dailySearchQuota) {
        this.dailySearchQuota = dailySearchQuota;
    }

    public Integer getDailyExportQuota() {
        return dailyExportQuota;
    }

    public void setDailyExportQuota(Integer dailyExportQuota) {
        this.dailyExportQuota = dailyExportQuota;
    }

    public Long getBytesOutPerDay() {
        return bytesOutPerDay;
    }

    public void setBytesOutPerDay(Long bytesOutPerDay) {
        this.bytesOutPerDay = bytesOutPerDay;
    }

    public Integer getConcurrentRequests() {
        return concurrentRequests;
    }

    public void setConcurrentRequests(Integer concurrentRequests) {
        this.concurrentRequests = concurrentRequests;
    }

    public Integer getRequestsPerMinute() {
        return requestsPerMinute;
    }

    public void setRequestsPerMinute(Integer requestsPerMinute) {
        this.requestsPerMinute = requestsPerMinute;
    }

    public Integer getBurstCapacity() {
        return burstCapacity;
    }

    public void setBurstCapacity(Integer burstCapacity) {
        this.burstCapacity = burstCapacity;
    }

    public Integer getMaxResultsPerRequest() {
        return maxResultsPerRequest;
    }

    public void setMaxResultsPerRequest(Integer maxResultsPerRequest) {
        this.maxResultsPerRequest = maxResultsPerRequest;
    }

    public Boolean getExportAllowed() {
        return exportAllowed;
    }

    public void setExportAllowed(Boolean exportAllowed) {
        this.exportAllowed = exportAllowed;
    }
}
