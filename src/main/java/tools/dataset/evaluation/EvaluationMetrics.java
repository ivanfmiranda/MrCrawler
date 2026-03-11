package tools.dataset.evaluation;

import java.util.LinkedHashMap;
import java.util.Map;

public final class EvaluationMetrics {
    private final double precisionBrand;
    private final double recallBrand;
    private final double f1Brand;
    private final double falsePositiveRateBrand;

    private final double precisionYear;
    private final double recallYear;
    private final double f1Year;

    private final double precisionPart;
    private final double recallPart;
    private final double f1Part;

    private final double accuracyContentType;
    private final double coverage;

    public EvaluationMetrics(
            double precisionBrand,
            double recallBrand,
            double f1Brand,
            double falsePositiveRateBrand,
            double precisionYear,
            double recallYear,
            double f1Year,
            double precisionPart,
            double recallPart,
            double f1Part,
            double accuracyContentType,
            double coverage
    ) {
        this.precisionBrand = precisionBrand;
        this.recallBrand = recallBrand;
        this.f1Brand = f1Brand;
        this.falsePositiveRateBrand = falsePositiveRateBrand;
        this.precisionYear = precisionYear;
        this.recallYear = recallYear;
        this.f1Year = f1Year;
        this.precisionPart = precisionPart;
        this.recallPart = recallPart;
        this.f1Part = f1Part;
        this.accuracyContentType = accuracyContentType;
        this.coverage = coverage;
    }

    public double precisionBrand() {
        return precisionBrand;
    }

    public double recallBrand() {
        return recallBrand;
    }

    public double f1Brand() {
        return f1Brand;
    }

    public double falsePositiveRateBrand() {
        return falsePositiveRateBrand;
    }

    public double precisionYear() {
        return precisionYear;
    }

    public double recallYear() {
        return recallYear;
    }

    public double f1Year() {
        return f1Year;
    }

    public double precisionPart() {
        return precisionPart;
    }

    public double recallPart() {
        return recallPart;
    }

    public double f1Part() {
        return f1Part;
    }

    public double accuracyContentType() {
        return accuracyContentType;
    }

    public double coverage() {
        return coverage;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("precisionBrand", precisionBrand);
        out.put("recallBrand", recallBrand);
        out.put("f1Brand", f1Brand);
        out.put("falsePositiveRateBrand", falsePositiveRateBrand);
        out.put("precisionYear", precisionYear);
        out.put("recallYear", recallYear);
        out.put("f1Year", f1Year);
        out.put("precisionPart", precisionPart);
        out.put("recallPart", recallPart);
        out.put("f1Part", f1Part);
        out.put("accuracyContentType", accuracyContentType);
        out.put("coverage", coverage);
        return out;
    }
}
