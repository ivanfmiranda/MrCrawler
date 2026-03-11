package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.NotBlank;

public class BillingPlanChangeRequest {
    @NotBlank
    private String planId;
    private boolean applyNow = true;
    private String reason;

    public String getPlanId() {
        return planId;
    }

    public void setPlanId(String planId) {
        this.planId = planId;
    }

    public boolean isApplyNow() {
        return applyNow;
    }

    public void setApplyNow(boolean applyNow) {
        this.applyNow = applyNow;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
