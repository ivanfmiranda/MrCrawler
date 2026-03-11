package com.example.autocrawlerdatasetgenerator.model;

public class CrawlJobRunRequest {
    private String jobPath;
    private String yaml;

    public String getJobPath() {
        return jobPath;
    }

    public void setJobPath(String jobPath) {
        this.jobPath = jobPath;
    }

    public String getYaml() {
        return yaml;
    }

    public void setYaml(String yaml) {
        this.yaml = yaml;
    }
}
