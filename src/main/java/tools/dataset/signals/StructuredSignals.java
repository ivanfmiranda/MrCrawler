package tools.dataset.signals;

import java.util.List;
import java.util.Map;

public record StructuredSignals(
        List<PartCodesNormalizer.PartCode> codes,
        DimensionsNormalizer.Dimensions dimensions,
        List<PartCodesNormalizer.CodeCandidate> codeCandidates,
        Map<String, Integer> codeStrategyHits,
        List<DimensionsNormalizer.DimensionCandidate> dimensionCandidates,
        Map<String, Integer> dimensionStrategyHits
) {
    public static StructuredSignals empty() {
        return new StructuredSignals(
                List.of(),
                DimensionsNormalizer.Dimensions.empty(),
                List.of(),
                Map.of(),
                List.of(),
                Map.of()
        );
    }
}

