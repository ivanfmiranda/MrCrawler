package tools.dataset.product;

public record ProductDimensions(
        Integer lengthMm,
        Integer widthMm,
        Integer heightMm,
        Integer weightG,
        String source,
        double confidence
) {
    public static ProductDimensions empty() {
        return new ProductDimensions(null, null, null, null, "", 0d);
    }

    public boolean hasAnyValue() {
        return lengthMm != null || widthMm != null || heightMm != null || weightG != null;
    }

    public boolean isThreeDimensional() {
        return lengthMm != null && widthMm != null && heightMm != null;
    }

    public boolean isComplete() {
        return isThreeDimensional() && weightG != null;
    }
}