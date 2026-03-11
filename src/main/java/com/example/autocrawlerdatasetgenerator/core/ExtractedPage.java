package com.example.autocrawlerdatasetgenerator.core;

import java.util.Set;

public record ExtractedPage(String title, String text, Set<String> links) {
}
