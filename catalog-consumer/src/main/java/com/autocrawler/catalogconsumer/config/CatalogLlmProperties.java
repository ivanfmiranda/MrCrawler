package com.autocrawler.catalogconsumer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "catalog.llm")
public class CatalogLlmProperties {
    private boolean enabled = false;
    private int timeoutMs = 3000;
    private int budgetPerMinute = 25;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(int timeoutMs) {
        this.timeoutMs = Math.max(100, timeoutMs);
    }

    public int getBudgetPerMinute() {
        return budgetPerMinute;
    }

    public void setBudgetPerMinute(int budgetPerMinute) {
        this.budgetPerMinute = Math.max(1, budgetPerMinute);
    }
}
