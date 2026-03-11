package tools.dataset.product;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public record ProductEntity(
        String id,
        String sourceUrl,
        String canonicalUrl,
        String name,
        String brand,
        String description,
        Double price,
        String currency,
        List<String> images,
        List<ProductCode> codes,
        ProductDimensions dimensions,
        List<SourceEvidence> evidence,
        boolean highConfidenceJsonLd,
        double confidence
) {
    public boolean hasUsefulCode() {
        if (codes == null || codes.isEmpty()) {
            return false;
        }
        for (ProductCode code : codes) {
            if (code != null && code.isUseful()) {
                return true;
            }
        }
        return false;
    }

    public int evidenceSourceCount() {
        if (evidence == null || evidence.isEmpty()) {
            return 0;
        }
        LinkedHashSet<String> distinct = new LinkedHashSet<>();
        for (SourceEvidence item : evidence) {
            if (item == null || item.source() == null || item.source().isBlank()) {
                continue;
            }
            distinct.add(item.source().trim().toLowerCase());
        }
        return distinct.size();
    }

    public boolean readyMarketplaceMl() {
        ProductDimensions dims = dimensions == null ? ProductDimensions.empty() : dimensions;
        boolean threeDimensions = dims.isThreeDimensional();
        boolean weightPlusTwoDims = dims.weightG() != null && countTwoOrMoreDimensions(dims);
        boolean hasDimensionsGate = threeDimensions || weightPlusTwoDims;
        boolean hasEvidenceGate = hasStrongJsonLdEvidence() || evidenceSourceCount() >= 2 || highConfidenceJsonLd;
        return hasDimensionsGate && hasUsefulCode() && hasEvidenceGate;
    }

    private boolean hasStrongJsonLdEvidence() {
        if (evidence == null || evidence.isEmpty()) {
            return false;
        }
        for (SourceEvidence item : evidence) {
            if (item == null || item.source() == null) {
                continue;
            }
            if ("jsonld".equals(item.source().trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static boolean countTwoOrMoreDimensions(ProductDimensions dims) {
        int count = 0;
        if (dims.lengthMm() != null) {
            count++;
        }
        if (dims.widthMm() != null) {
            count++;
        }
        if (dims.heightMm() != null) {
            count++;
        }
        return count >= 2;
    }
}
