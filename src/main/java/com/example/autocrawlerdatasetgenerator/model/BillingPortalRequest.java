package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.NotBlank;

public class BillingPortalRequest {
    @NotBlank
    private String customerId;
    @NotBlank
    private String returnUrl;

    public String getCustomerId() {
        return customerId;
    }

    public void setCustomerId(String customerId) {
        this.customerId = customerId;
    }

    public String getReturnUrl() {
        return returnUrl;
    }

    public void setReturnUrl(String returnUrl) {
        this.returnUrl = returnUrl;
    }
}
