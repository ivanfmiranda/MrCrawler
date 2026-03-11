package com.autocrawler.catalogconsumer.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

public final class StableHash {
    private StableHash() {
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to hash value", e);
        }
    }

    public static String prefixedId(String prefix, String value, int size) {
        String hash = sha256Hex(value);
        int safeSize = Math.max(8, Math.min(hash.length(), size));
        return prefix + "_" + hash.substring(0, safeSize);
    }
}
