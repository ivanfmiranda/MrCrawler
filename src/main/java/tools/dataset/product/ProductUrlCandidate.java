package tools.dataset.product;

import java.util.List;

public record ProductUrlCandidate(
        String sourceUrl,
        String candidateUrl,
        String canonicalUrl,
        String anchorText,
        double score,
        List<String> reasons
) {
}