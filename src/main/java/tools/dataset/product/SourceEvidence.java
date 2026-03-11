package tools.dataset.product;

public record SourceEvidence(
        String attribute,
        String source,
        String fieldPath,
        String snippet,
        double confidence,
        String url
) {
}