package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

final class TextFingerprintUtils {
    private static final Pattern TOKEN_SPLIT = Pattern.compile("[^a-z0-9]+");

    private TextFingerprintUtils() {
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString((input == null ? "" : input).hashCode());
        }
    }

    static long simHash64(String input) {
        List<String> tokens = tokens(input);
        if (tokens.isEmpty()) {
            return 0L;
        }
        int[] vector = new int[64];
        for (String token : tokens) {
            long hash = hash64(token);
            for (int bit = 0; bit < 64; bit++) {
                long mask = 1L << bit;
                vector[bit] += ((hash & mask) == 0L) ? -1 : 1;
            }
        }
        long result = 0L;
        for (int bit = 0; bit < 64; bit++) {
            if (vector[bit] > 0) {
                result |= (1L << bit);
            }
        }
        return result;
    }

    static int hammingDistance(long left, long right) {
        return Long.bitCount(left ^ right);
    }

    static int[] minHashSignature(String input, int numHashes, int shingleSize) {
        int safeNumHashes = Math.max(1, Math.min(128, numHashes));
        int safeShingleSize = Math.max(1, Math.min(6, shingleSize));
        Set<String> shingles = shingles(input, safeShingleSize);
        int[] signature = new int[safeNumHashes];
        Arrays.fill(signature, Integer.MAX_VALUE);
        if (shingles.isEmpty()) {
            Arrays.fill(signature, 0);
            return signature;
        }

        for (String shingle : shingles) {
            int base = shingle.hashCode();
            for (int i = 0; i < safeNumHashes; i++) {
                int mixed = mix(base, i * 0x9E3779B9);
                if (mixed < signature[i]) {
                    signature[i] = mixed;
                }
            }
        }
        return signature;
    }

    static double signatureSimilarity(int[] left, int[] right) {
        if (left == null || right == null || left.length == 0 || right.length == 0 || left.length != right.length) {
            return 0d;
        }
        int equal = 0;
        for (int i = 0; i < left.length; i++) {
            if (left[i] == right[i]) {
                equal++;
            }
        }
        return equal / (double) left.length;
    }

    private static List<String> tokens(String input) {
        if (input == null || input.isBlank()) {
            return List.of();
        }
        String normalized = input.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        String[] split = TOKEN_SPLIT.split(normalized);
        List<String> out = new ArrayList<>();
        for (String token : split) {
            if (token != null && !token.isBlank()) {
                out.add(token);
            }
        }
        return out;
    }

    private static Set<String> shingles(String input, int size) {
        List<String> tokens = tokens(input);
        if (tokens.isEmpty()) {
            return Set.of();
        }
        if (tokens.size() <= size) {
            return Set.of(String.join(" ", tokens));
        }
        Set<String> out = new TreeSet<>();
        for (int i = 0; i <= tokens.size() - size; i++) {
            out.add(String.join(" ", tokens.subList(i, i + size)));
        }
        return out;
    }

    private static long hash64(String token) {
        long h = 1125899906842597L;
        for (int i = 0; i < token.length(); i++) {
            h = 31 * h + token.charAt(i);
        }
        return h;
    }

    private static int mix(int value, int seed) {
        int h = value ^ seed;
        h ^= (h >>> 16);
        h *= 0x7feb352d;
        h ^= (h >>> 15);
        h *= 0x846ca68b;
        h ^= (h >>> 16);
        return h;
    }
}
