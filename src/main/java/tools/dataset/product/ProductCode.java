package tools.dataset.product;

import java.util.Locale;
import java.util.Objects;

public record ProductCode(
        String type,
        String value,
        String brand,
        double confidence,
        String provenance
) {
    public ProductCode {
        type = safeUpper(type);
        value = safeUpper(value);
        brand = safeUpperOrNull(brand);
        confidence = clamp(confidence);
        provenance = provenance == null ? "" : provenance.trim();
    }

    public String key() {
        return type + "|" + value + "|" + (brand == null ? "" : brand);
    }

    public boolean isUseful() {
        if (value == null || value.isBlank()) {
            return false;
        }
        return switch (type) {
            case "GTIN", "EAN" -> CodesExtractor.isValidGtin(value);
            case "OEM", "MPN", "SKU", "SKU_SELLER", "CROSS_REF" -> hasLetterAndDigit(value);
            case "MANUFACTURER" -> hasLetterAndDigit(value) && brand != null && !brand.isBlank();
            default -> false;
        };
    }

    private static boolean hasLetterAndDigit(String value) {
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isLetter(ch)) {
                hasLetter = true;
            } else if (Character.isDigit(ch)) {
                hasDigit = true;
            }
        }
        return hasLetter && hasDigit;
    }

    private static String safeUpper(String value) {
        String out = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        return out.replaceAll("[^A-Z0-9_]", "");
    }

    private static String safeUpperOrNull(String value) {
        String out = safeUpper(value);
        return out.isBlank() ? null : out;
    }

    private static double clamp(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, value));
    }
}