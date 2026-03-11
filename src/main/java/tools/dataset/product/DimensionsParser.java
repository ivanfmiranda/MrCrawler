package tools.dataset.product;

import tools.dataset.DatasetTextHeuristics;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DimensionsParser {
    private static final Pattern LABELED_HEIGHT = Pattern.compile(
            "(?i)\\b(?:altura|height|a)\\s*[:=\\-]?\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m)\\b"
    );
    private static final Pattern LABELED_WIDTH = Pattern.compile(
            "(?i)\\b(?:largura|width|l)\\s*[:=\\-]?\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m)\\b"
    );
    private static final Pattern LABELED_LENGTH = Pattern.compile(
            "(?i)\\b(?:comprimento|length|profundidade|depth|c)\\s*[:=\\-]?\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m)\\b"
    );
    private static final Pattern WEIGHT = Pattern.compile(
            "(?i)\\b(?:peso|weight)\\s*[:=\\-]?\\s*(\\d{1,5}(?:[\\.,]\\d{1,3})?)\\s*(kg|g)\\b"
    );
    private static final Pattern COMPACT_3D = Pattern.compile(
            "(?i)(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*[xX\\u00D7]\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*[xX\\u00D7]\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m)\\b"
    );
    private static final Pattern COMPACT_2D = Pattern.compile(
            "(?i)(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*[xX\\u00D7]\\s*(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m)\\b"
    );

    public ProductDimensions parse(String text) {
        String source = DatasetTextHeuristics.safe(text);
        if (source.isBlank()) {
            return ProductDimensions.empty();
        }

        Integer lengthMm = null;
        Integer widthMm = null;
        Integer heightMm = null;
        Integer weightG = null;
        String detectedSource = "regex";
        double confidence = 0d;

        Matcher compact3d = COMPACT_3D.matcher(source);
        if (compact3d.find()) {
            Integer a = toMillimeters(compact3d.group(1), compact3d.group(4));
            Integer b = toMillimeters(compact3d.group(2), compact3d.group(4));
            Integer c = toMillimeters(compact3d.group(3), compact3d.group(4));
            if (isValidDimension(a) && isValidDimension(b) && isValidDimension(c)) {
                lengthMm = a;
                widthMm = b;
                heightMm = c;
                confidence = Math.max(confidence, 0.88d);
                detectedSource = "regex_3d";
            }
        }

        if (lengthMm == null || widthMm == null) {
            Matcher compact2d = COMPACT_2D.matcher(source);
            if (compact2d.find()) {
                Integer a = toMillimeters(compact2d.group(1), compact2d.group(3));
                Integer b = toMillimeters(compact2d.group(2), compact2d.group(3));
                if (isValidDimension(a) && isValidDimension(b)) {
                    if (lengthMm == null) {
                        lengthMm = a;
                    }
                    if (widthMm == null) {
                        widthMm = b;
                    }
                    confidence = Math.max(confidence, 0.74d);
                    if ("regex".equals(detectedSource)) {
                        detectedSource = "regex_2d";
                    }
                }
            }
        }

        Integer labeledLength = findDimension(source, LABELED_LENGTH);
        Integer labeledWidth = findDimension(source, LABELED_WIDTH);
        Integer labeledHeight = findDimension(source, LABELED_HEIGHT);
        if (labeledLength != null) {
            lengthMm = labeledLength;
            confidence = Math.max(confidence, 0.90d);
            detectedSource = "regex_labeled";
        }
        if (labeledWidth != null) {
            widthMm = labeledWidth;
            confidence = Math.max(confidence, 0.90d);
            detectedSource = "regex_labeled";
        }
        if (labeledHeight != null) {
            heightMm = labeledHeight;
            confidence = Math.max(confidence, 0.90d);
            detectedSource = "regex_labeled";
        }

        Matcher weightMatcher = WEIGHT.matcher(source);
        if (weightMatcher.find()) {
            Integer parsed = toGrams(weightMatcher.group(1), weightMatcher.group(2));
            if (isValidWeight(parsed)) {
                weightG = parsed;
                confidence = Math.max(confidence, 0.90d);
                if ("regex".equals(detectedSource)) {
                    detectedSource = "regex_weight";
                }
            }
        }

        if (lengthMm == null && widthMm == null && heightMm == null && weightG == null) {
            return ProductDimensions.empty();
        }

        double finalConfidence = confidence;
        if (lengthMm != null && widthMm != null && heightMm != null) {
            finalConfidence = Math.max(finalConfidence, 0.82d);
        }
        if (weightG != null) {
            finalConfidence = Math.min(1d, finalConfidence + 0.05d);
        }

        return new ProductDimensions(
                lengthMm,
                widthMm,
                heightMm,
                weightG,
                detectedSource,
                round3(finalConfidence)
        );
    }

    public Integer parseDimensionValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher matcher = Pattern.compile("(?i)(\\d{1,4}(?:[\\.,]\\d{1,2})?)\\s*(mm|cm|m)\\b").matcher(raw);
        if (!matcher.find()) {
            return null;
        }
        Integer value = toMillimeters(matcher.group(1), matcher.group(2));
        return isValidDimension(value) ? value : null;
    }

    public Integer parseWeightValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher matcher = Pattern.compile("(?i)(\\d{1,5}(?:[\\.,]\\d{1,3})?)\\s*(kg|g)\\b").matcher(raw);
        if (!matcher.find()) {
            return null;
        }
        Integer value = toGrams(matcher.group(1), matcher.group(2));
        return isValidWeight(value) ? value : null;
    }

    private static Integer findDimension(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            Integer value = toMillimeters(matcher.group(1), matcher.group(2));
            if (isValidDimension(value)) {
                return value;
            }
        }
        return null;
    }

    private static Integer toMillimeters(String numberRaw, String unitRaw) {
        Double value = parseNumber(numberRaw);
        if (value == null) {
            return null;
        }
        String unit = unitRaw == null ? "" : unitRaw.trim().toUpperCase(Locale.ROOT);
        double multiplier = switch (unit) {
            case "MM" -> 1d;
            case "CM" -> 10d;
            case "M" -> 1000d;
            default -> -1d;
        };
        if (multiplier <= 0d) {
            return null;
        }
        return (int) Math.round(value * multiplier);
    }

    private static Integer toGrams(String numberRaw, String unitRaw) {
        Double value = parseNumber(numberRaw);
        if (value == null) {
            return null;
        }
        String unit = unitRaw == null ? "" : unitRaw.trim().toUpperCase(Locale.ROOT);
        double grams = switch (unit) {
            case "KG" -> value * 1000d;
            case "G" -> value;
            default -> -1d;
        };
        if (grams <= 0d) {
            return null;
        }
        return (int) Math.round(grams);
    }

    private static Double parseNumber(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().replaceAll("\\s+", "");
        if (value.contains(",") && value.contains(".")) {
            if (value.lastIndexOf(',') > value.lastIndexOf('.')) {
                value = value.replace(".", "").replace(',', '.');
            } else {
                value = value.replace(",", "");
            }
        } else if (value.contains(",")) {
            value = value.replace(',', '.');
        }
        try {
            return Double.parseDouble(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean isValidDimension(Integer value) {
        return value != null && value >= 1 && value <= 5_000;
    }

    private static boolean isValidWeight(Integer value) {
        return value != null && value >= 1 && value <= 200_000;
    }

    private static double round3(double value) {
        return Math.round(Math.max(0d, Math.min(1d, value)) * 1000d) / 1000d;
    }
}