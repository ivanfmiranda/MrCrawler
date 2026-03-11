package tools.dataset.product;

import tools.dataset.DatasetTextHeuristics;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class EvidenceBuilder {
    private final String url;
    private final LinkedHashMap<String, SourceEvidence> byKey = new LinkedHashMap<>();

    public EvidenceBuilder(String url) {
        this.url = DatasetTextHeuristics.safe(url);
    }

    public void add(String attribute, String source, String fieldPath, String snippet, double confidence) {
        String safeAttribute = DatasetTextHeuristics.safe(attribute).trim();
        String safeSource = DatasetTextHeuristics.safe(source).trim();
        String safeFieldPath = DatasetTextHeuristics.safe(fieldPath).trim();
        String safeSnippet = DatasetTextHeuristics.preview(DatasetTextHeuristics.safe(snippet), 200);
        if (safeAttribute.isBlank() || safeSource.isBlank()) {
            return;
        }
        String key = safeAttribute.toLowerCase() + "|" + safeSource.toLowerCase() + "|"
                + safeFieldPath.toLowerCase() + "|" + safeSnippet.toLowerCase();
        SourceEvidence current = byKey.get(key);
        if (current == null || confidence >= current.confidence()) {
            byKey.put(key, new SourceEvidence(
                    safeAttribute,
                    safeSource,
                    safeFieldPath,
                    safeSnippet,
                    clamp(confidence),
                    url
            ));
        }
    }

    public List<SourceEvidence> build() {
        return List.copyOf(byKey.values());
    }

    public int distinctSources() {
        Set<String> sources = new LinkedHashSet<>();
        for (SourceEvidence item : byKey.values()) {
            if (item.source() == null || item.source().isBlank()) {
                continue;
            }
            sources.add(item.source().toLowerCase());
        }
        return sources.size();
    }

    public Map<String, Long> sourceHistogram() {
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        for (SourceEvidence item : byKey.values()) {
            if (item.source() == null || item.source().isBlank()) {
                continue;
            }
            out.merge(item.source().toLowerCase(), 1L, Long::sum);
        }
        return Map.copyOf(out);
    }

    private static double clamp(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, value));
    }
}