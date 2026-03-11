package com.autocrawler.catalogconsumer.util;

import com.autocrawler.catalogconsumer.domain.enums.CodeType;

import java.util.Locale;

public final class CodeUtils {
    private CodeUtils() {
    }

    public static CodeType mapType(String raw) {
        String value = TextNormalizer.safe(raw).trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "GTIN" -> CodeType.GTIN;
            case "EAN" -> CodeType.EAN;
            case "OEM" -> CodeType.OEM;
            case "SKU", "SKU_SELLER" -> CodeType.SKU;
            case "MPN" -> CodeType.MPN;
            case "CROSS_REF" -> CodeType.CROSS_REF;
            case "MANUFACTURER" -> CodeType.MANUFACTURER;
            default -> CodeType.OTHER;
        };
    }

    public static String normalizeCodeValue(CodeType type, String raw) {
        String value = TextNormalizer.safe(raw).toUpperCase(Locale.ROOT);
        return switch (type) {
            case GTIN, EAN -> value.replaceAll("[^0-9]", "");
            default -> value.replaceAll("[^A-Z0-9]", "");
        };
    }

    public static boolean isUseful(CodeType type, String value, String brand) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.trim();
        if (normalized.length() < 5) {
            return false;
        }
        if (type == CodeType.GTIN || type == CodeType.EAN) {
            return isValidGtin(normalized);
        }
        if (type == CodeType.MANUFACTURER) {
            return hasLetterAndDigit(normalized) && brand != null && !brand.isBlank();
        }
        if (type == CodeType.OEM || type == CodeType.MPN || type == CodeType.SKU || type == CodeType.CROSS_REF) {
            return hasLetterAndDigit(normalized);
        }
        return false;
    }

    public static boolean hasLetterAndDigit(String value) {
        boolean hasDigit = false;
        boolean hasLetter = false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isDigit(ch)) {
                hasDigit = true;
            } else if (Character.isLetter(ch)) {
                hasLetter = true;
            }
        }
        return hasDigit && hasLetter;
    }

    public static boolean isValidGtin(String digits) {
        if (digits == null || !digits.matches("\\d{8}|\\d{12}|\\d{13}|\\d{14}")) {
            return false;
        }
        int checkDigit = digits.charAt(digits.length() - 1) - '0';
        int sum = 0;
        int positionFromRight = 1;
        for (int i = digits.length() - 2; i >= 0; i--, positionFromRight++) {
            int digit = digits.charAt(i) - '0';
            int multiplier = (positionFromRight % 2 == 1) ? 3 : 1;
            sum += digit * multiplier;
        }
        int computed = (10 - (sum % 10)) % 10;
        return computed == checkDigit;
    }
}
