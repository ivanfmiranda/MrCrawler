package com.autocrawler.catalogconsumer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "catalog.import")
public class CatalogImportProperties {
    private int asyncThreadPoolSize = 2;
    private String exportsDir = "exports/catalog-consumer";
    private boolean persistRawRecords = true;

    public int getAsyncThreadPoolSize() {
        return asyncThreadPoolSize;
    }

    public void setAsyncThreadPoolSize(int asyncThreadPoolSize) {
        this.asyncThreadPoolSize = Math.max(1, asyncThreadPoolSize);
    }

    public String getExportsDir() {
        return exportsDir;
    }

    public void setExportsDir(String exportsDir) {
        this.exportsDir = exportsDir;
    }

    public boolean isPersistRawRecords() {
        return persistRawRecords;
    }

    public void setPersistRawRecords(boolean persistRawRecords) {
        this.persistRawRecords = persistRawRecords;
    }
}
