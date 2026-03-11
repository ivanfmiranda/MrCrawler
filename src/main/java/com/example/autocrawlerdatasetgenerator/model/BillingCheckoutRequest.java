package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.NotBlank;

public class BillingCheckoutRequest {
    private String customerId;
    @NotBlank
    private String planId;
    @NotBlank
    private String successUrl;
    @NotBlank
    private String cancelUrl;

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public String getPlanId() {
        return planId;
    }

    public void setPlanId(String planId) {
        this.planId = planId;
    }

    public String getSuccessUrl() {
        return successUrl;
    }

    public void setSuccessUrl(String successUrl) {
        this.successUrl = successUrl;
    }

    public String getCancelUrl() {
        return cancelUrl;
    }

    public void setCancelUrl(String cancelUrl) {
        this.cancelUrl = cancelUrl;
    }
}
