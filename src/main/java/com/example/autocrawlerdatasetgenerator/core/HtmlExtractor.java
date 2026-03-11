package com.example.autocrawlerdatasetgenerator.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

public class HtmlExtractor {
    private final List<ContentExtractorPlugin> plugins;

    public HtmlExtractor() {
        this(List.of(
                new PlainTextContentExtractor(),
                new HtmlMainContentExtractor()
        ));
    }

    public HtmlExtractor(List<ContentExtractorPlugin> plugins) {
        this.plugins = plugins == null ? List.of() : List.copyOf(plugins);
    }

    public ExtractedPage extract(String url, String body, String contentType) {
        return extract(url, body, contentType, List.of());
    }

    public ExtractedPage extract(
            String url,
            String body,
            String contentType,
            List<String> enabledExtractors
    ) {
        Set<String> enabled = normalizeEnabled(enabledExtractors);
        List<ContentExtractorPlugin> candidates = new ArrayList<>();
        for (ContentExtractorPlugin plugin : plugins) {
            if (!enabled.isEmpty() && !enabled.contains(plugin.id().toLowerCase(Locale.ROOT))) {
                continue;
            }
            candidates.add(plugin);
        }
        if (candidates.isEmpty()) {
            return new ExtractedPage("", "", Set.of());
        }

        for (ContentExtractorPlugin plugin : candidates) {
            if (!plugin.supports(url, contentType, body)) {
                continue;
            }
            return plugin.extract(url, body, contentType);
        }
        return candidates.get(0).extract(url, body, contentType);
    }

    public List<String> availableExtractors() {
        return plugins.stream().map(ContentExtractorPlugin::id).collect(Collectors.toList());
    }

    private static Set<String> normalizeEnabled(List<String> enabledExtractors) {
        if (enabledExtractors == null || enabledExtractors.isEmpty()) {
            return Set.of();
        }
        return enabledExtractors.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(v -> v.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }
}
