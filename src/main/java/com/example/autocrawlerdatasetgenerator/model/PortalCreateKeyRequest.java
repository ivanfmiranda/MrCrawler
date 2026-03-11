package com.example.autocrawlerdatasetgenerator.model;

public class PortalCreateKeyRequest {
    private String name;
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

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPlan() {
        return plan;
    }

    public void setPlan(String plan) {
        this.plan = plan;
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
