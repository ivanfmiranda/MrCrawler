package com.example.autocrawlerdatasetgenerator.model;

public record AdminCrawlConfigPreset(
        String configId,
        String configName,
        AdminCrawlForm form,
        String createdAt,
        String updatedAt
) {
    public String label() {
        String name = configName == null ? "" : configName.trim();
        String updated = updatedAt == null ? "" : updatedAt.trim();
        if (name.isBlank()) {
            return updated.isBlank() ? "(unnamed)" : "(unnamed) - " + updated;
        }
        return updated.isBlank() ? name : name + " - " + updated;
    }
}
