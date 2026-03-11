package com.example.autocrawlerdatasetgenerator.core;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public class ScopePolicy {
    private static final List<String> DEFAULT_BLOCKED_PREFIXES = List.of(
            "/login", "/signin", "/account", "/cookie", "/consent", "/privacy", "/terms",
            "/ajax", "/wp-admin", "/search"
    );
    private static final List<String> DEFAULT_BLOCKED_REGEXES = List.of(
            ".*/page/[2-9][0-9]*(/.*)?$",
            ".*/tag/.*",
            ".*/tags/.*"
    );

    private final List<String> allowedPathPrefixes;
    private final List<String> blockedPathContains;
    private final List<String> blockedPathPrefixes;
    private final List<Pattern> blockedPathRegexes;
    private final Map<String, Integer> bucketLimits;
    private final Map<String, Integer> bucketCounts = new HashMap<>();

    public ScopePolicy(
            List<String> allowedPathPrefixes,
            List<String> blockedPathContains,
            Map<String, Integer> bucketLimits
    ) {
        this(allowedPathPrefixes, blockedPathContains, List.of(), List.of(), bucketLimits);
    }

    public ScopePolicy(
            List<String> allowedPathPrefixes,
            List<String> blockedPathContains,
            List<String> blockedPathPrefixes,
            List<String> blockedPathRegexes,
            Map<String, Integer> bucketLimits
    ) {
        this.allowedPathPrefixes = normalizePrefixes(allowedPathPrefixes);
        this.blockedPathContains = normalizeContains(blockedPathContains);
        this.blockedPathPrefixes = normalizeBlockedPrefixes(blockedPathPrefixes);
        this.blockedPathRegexes = compileBlockedRegexes(blockedPathRegexes);
        this.bucketLimits = normalizeBucketLimits(bucketLimits);
    }

    public boolean isAllowed(String canonicalUrl) {
        String path = pathOf(canonicalUrl);
        if (path.isBlank()) {
            return false;
        }

        for (String blockedFragment : blockedPathContains) {
            if (path.contains(blockedFragment)) {
                return false;
            }
        }
        for (String blockedPrefix : blockedPathPrefixes) {
            if (path.startsWith(blockedPrefix)) {
                return false;
            }
        }
        for (Pattern blockedRegex : blockedPathRegexes) {
            if (blockedRegex.matcher(path).matches()) {
                return false;
            }
        }

        if (allowedPathPrefixes.isEmpty()) {
            return true;
        }
        for (String allowedPrefix : allowedPathPrefixes) {
            if (path.startsWith(allowedPrefix)) {
                return true;
            }
        }
        return false;
    }

    public synchronized boolean tryAcquireBucket(String canonicalUrl) {
        if (bucketLimits.isEmpty()) {
            return true;
        }

        String path = pathOf(canonicalUrl);
        if (path.isBlank()) {
            return false;
        }

        List<String> matchingBuckets = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : bucketLimits.entrySet()) {
            String bucketPrefix = entry.getKey();
            if (!path.startsWith(bucketPrefix)) {
                continue;
            }
            int current = bucketCounts.getOrDefault(bucketPrefix, 0);
            if (current >= entry.getValue()) {
                return false;
            }
            matchingBuckets.add(bucketPrefix);
        }

        for (String bucketPrefix : matchingBuckets) {
            bucketCounts.merge(bucketPrefix, 1, Integer::sum);
        }
        return true;
    }

    public synchronized Map<String, Integer> snapshotBucketCounts() {
        return new HashMap<>(bucketCounts);
    }

    public synchronized void restoreBucketCounts(Map<String, Integer> restoredCounts) {
        bucketCounts.clear();
        if (restoredCounts == null || restoredCounts.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Integer> entry : restoredCounts.entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            String normalizedPrefix = normalizePathPrefix(entry.getKey());
            if (normalizedPrefix.isBlank()) {
                continue;
            }
            bucketCounts.put(normalizedPrefix, entry.getValue());
        }
    }

    private static List<String> normalizePrefixes(List<String> prefixes) {
        List<String> out = new ArrayList<>();
        if (prefixes == null) {
            return out;
        }
        for (String prefix : prefixes) {
            String normalized = normalizePathPrefix(prefix);
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static List<String> normalizeContains(List<String> blockedContains) {
        List<String> out = new ArrayList<>();
        if (blockedContains == null) {
            return out;
        }
        for (String blocked : blockedContains) {
            if (blocked == null) {
                continue;
            }
            String normalized = blocked.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static List<String> normalizeBlockedPrefixes(List<String> blockedPrefixes) {
        List<String> out = new ArrayList<>();
        for (String def : DEFAULT_BLOCKED_PREFIXES) {
            String normalized = normalizePathPrefix(def);
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        if (blockedPrefixes == null) {
            return out;
        }
        for (String prefix : blockedPrefixes) {
            String normalized = normalizePathPrefix(prefix);
            if (!normalized.isBlank() && !out.contains(normalized)) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static List<Pattern> compileBlockedRegexes(List<String> blockedRegexes) {
        List<Pattern> patterns = new ArrayList<>();
        for (String regex : DEFAULT_BLOCKED_REGEXES) {
            compile(patterns, regex);
        }
        if (blockedRegexes == null) {
            return patterns;
        }
        for (String regex : blockedRegexes) {
            compile(patterns, regex);
        }
        return patterns;
    }

    private static void compile(List<Pattern> target, String rawRegex) {
        if (rawRegex == null || rawRegex.isBlank()) {
            return;
        }
        try {
            target.add(Pattern.compile(rawRegex, Pattern.CASE_INSENSITIVE));
        } catch (PatternSyntaxException ignored) {
        }
    }

    private static Map<String, Integer> normalizeBucketLimits(Map<String, Integer> source) {
        Map<String, Integer> out = new HashMap<>();
        if (source == null || source.isEmpty()) {
            return out;
        }
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            String prefix = normalizePathPrefix(entry.getKey());
            if (prefix.isBlank()) {
                continue;
            }
            out.put(prefix, entry.getValue());
        }
        return out;
    }

    private static String normalizePathPrefix(String prefix) {
        if (prefix == null) {
            return "";
        }
        String normalized = prefix.trim().toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) {
            return "";
        }
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        if (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static String pathOf(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (path == null || path.isBlank()) {
                return "/";
            }
            String normalized = path.toLowerCase(Locale.ROOT);
            if (!normalized.startsWith("/")) {
                normalized = "/" + normalized;
            }
            return normalized;
        } catch (Exception e) {
            return "";
        }
    }
}
