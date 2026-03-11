package com.example.autocrawlerdatasetgenerator.model;

public record AdminInstanceInfo(
        String instanceName,
        String port,
        String databaseName,
        String buildHash
) {
    public String buildHashShort() {
        if (buildHash == null || buildHash.isBlank()) {
            return "unknown";
        }
        String value = buildHash.trim();
        return value.length() <= 12 ? value : value.substring(0, 12);
    }
}
