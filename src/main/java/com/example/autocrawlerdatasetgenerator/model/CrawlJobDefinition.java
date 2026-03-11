package com.example.autocrawlerdatasetgenerator.model;

import java.util.ArrayList;
import java.util.List;

public class CrawlJobDefinition {
    private String name;
    private String description;
    private List<String> allowedDomains = new ArrayList<>();
    private CrawlRequest request = new CrawlRequest();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<String> getAllowedDomains() {
        return allowedDomains;
    }

    public void setAllowedDomains(List<String> allowedDomains) {
        this.allowedDomains = allowedDomains;
    }

    public CrawlRequest getRequest() {
        return request;
    }

    public void setRequest(CrawlRequest request) {
        this.request = request;
    }
}
