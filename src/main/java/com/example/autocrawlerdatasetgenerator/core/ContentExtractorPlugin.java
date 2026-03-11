package com.example.autocrawlerdatasetgenerator.core;

public interface ContentExtractorPlugin {
    String id();

    boolean supports(String url, String contentType, String body);

    ExtractedPage extract(String url, String body, String contentType);
}
