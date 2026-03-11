package tools.dataset.signals;

import tools.dataset.DatasetTextHeuristics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PartNumberExtractor {
    private static final Pattern LABEL_PREFIX_PATTERN = Pattern.compile(
            "(?i)^(?:cod(?:igo)?|ref(?:er(?:e|\\u00EA)ncia)?|sku|pn|p/n|oem|oe|part\\s*number)\\s*[:#\\-]*\\s*"
    );
    private static final Pattern LABELED_CODE_PATTERN = Pattern.compile(
            "(?i)\\b(?:cod(?:igo)?|ref(?:er(?:e|\\u00EA)ncia)?|sku|pn|p/n|oem|oe|part\\s*number)\\s*[:#\\-]?\\s*([a-z0-9]+(?:[\\-/ ]+[a-z0-9]+){0,3}?)(?=\\s+(?:cod(?:igo)?|ref(?:er(?:e|\\u00EA)ncia)?|sku|pn|p/n|oem|oe|part\\s*number)\\b|[\\s,;.)\\]]|$)"
    );
    private static final Pattern AFTERMARKET_PATTERN = Pattern.compile(
            "(?i)\\b(?:bosch\\s+[a-z0-9]{5,14}|skf\\s+[a-z0-9]{2,8}(?:[\\s-][a-z0-9]{2,8})?|trw\\s+[a-z0-9]{4,12})\\b"
    );
    private static final Pattern OEM_SPACED_PATTERN = Pattern.compile(
            "(?i)\\b[a-z0-9]{2,4}(?:[\\s-][a-z0-9]{1,4}){2,4}\\b"
    );
    private static final Pattern OEM_COMPACT_PATTERN = Pattern.compile(
            "(?i)\\b[a-z0-9]{6,16}\\b"
    );

    private static final Pattern URL_PATTERN = Pattern.compile("(?i)https?://|www\\.");
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?i)r\\$\\s?\\d|\\d{1,3}(?:\\.\\d{3})*,\\d{2}");
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "(?i)\\b\\d{1,2}[/-]\\d{1,2}(?:[/-]\\d{2,4})\\b|\\b\\d{4}[/-]\\d{1,2}[/-]\\d{1,2}\\b"
    );
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?i)(?:\\+?\\d{1,3}[\\s-]*)?(?:\\(?\\d{2}\\)?[\\s-]*)?\\d{4,5}[\\s-]?\\d{4}"
    );
    private static final Pattern ONLY_DIGITS_PATTERN = Pattern.compile("^\\d+$");
    private static final Pattern LETTER_PATTERN = Pattern.compile("[A-Z]");
    private static final Pattern DIGIT_PATTERN = Pattern.compile("\\d");

    public List<String> extract(String text) {
        String source = DatasetTextHeuristics.safe(text);
        if (source.isBlank()) {
            return List.of();
        }

        List<Candidate> candidates = new ArrayList<>();
        collect(candidates, source, LABELED_CODE_PATTERN, MatchType.LABELED, 1);
        collect(candidates, source, AFTERMARKET_PATTERN, MatchType.AFTERMARKET, 2);
        collect(candidates, source, OEM_SPACED_PATTERN, MatchType.OEM_SPACED, 3);
        collect(candidates, source, OEM_COMPACT_PATTERN, MatchType.OEM_COMPACT, 4);

        candidates.sort(
                Comparator.comparingInt(Candidate::start)
                        .thenComparingInt(Candidate::priority)
                        .thenComparing((left, right) -> Integer.compare(right.length(), left.length()))
        );

        List<Candidate> acceptedSpans = new ArrayList<>();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (Candidate candidate : candidates) {
            if (isContained(candidate, acceptedSpans)) {
                continue;
            }
            String normalized = normalizeCandidate(candidate.raw(), candidate.type());
            if (!isValid(candidate, normalized)) {
                continue;
            }
            if (out.add(normalized)) {
                acceptedSpans.add(candidate);
            }
        }
        return List.copyOf(out);
    }

    public Map<String, Object> ruleSummary() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("patterns", Map.of(
                "labeled", LABELED_CODE_PATTERN.pattern(),
                "aftermarket", AFTERMARKET_PATTERN.pattern(),
                "oemSpaced", OEM_SPACED_PATTERN.pattern(),
                "oemCompact", OEM_COMPACT_PATTERN.pattern()
        ));
        map.put("normalization", "uppercase_strip_labels_compact_separators");
        map.put("guards", List.of(
                "ignore_prices",
                "ignore_phone_numbers",
                "ignore_dates",
                "ignore_urls",
                "ignore_pure_years",
                "ignore_short_tokens"
        ));
        return map;
    }

    private static void collect(
            List<Candidate> out,
            String text,
            Pattern pattern,
            MatchType type,
            int priority
    ) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String value;
            int start;
            int end;
            if (type == MatchType.LABELED && matcher.groupCount() >= 1) {
                value = matcher.group(1);
                start = matcher.start(1);
                end = matcher.end(1);
            } else {
                value = matcher.group();
                start = matcher.start();
                end = matcher.end();
            }
            if (value == null || value.isBlank()) {
                continue;
            }
            out.add(new Candidate(start, end, priority, type, value));
        }
    }

    private static boolean isContained(Candidate candidate, List<Candidate> accepted) {
        for (Candidate span : accepted) {
            if (candidate.start() >= span.start() && candidate.end() <= span.end()) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeCandidate(String raw, MatchType type) {
        String normalized = DatasetTextHeuristics.compactWhitespace(raw).toUpperCase(Locale.ROOT);
        normalized = LABEL_PREFIX_PATTERN.matcher(normalized).replaceFirst("");
        normalized = normalized.replaceAll("[^A-Z0-9\\-/ ]", " ");
        normalized = DatasetTextHeuristics.compactWhitespace(normalized);
        if (normalized.isBlank()) {
            return "";
        }

        if (type == MatchType.AFTERMARKET) {
            String[] pieces = normalized.split("\\s+", 2);
            if (pieces.length < 2) {
                return "";
            }
            String brand = pieces[0];
            String code = pieces[1].replaceAll("[\\s\\-/]+", "");
            if (code.isBlank()) {
                return "";
            }
            return brand + " " + code;
        }

        return normalized.replaceAll("[\\s\\-/]+", "");
    }

    private static boolean isValid(Candidate candidate, String normalized) {
        if (normalized.isBlank() || normalized.length() < 5) {
            return false;
        }

        String raw = DatasetTextHeuristics.safe(candidate.raw()).toUpperCase(Locale.ROOT);
        if (URL_PATTERN.matcher(raw).find() || URL_PATTERN.matcher(normalized).find()) {
            return false;
        }
        if (PRICE_PATTERN.matcher(raw).find()) {
            return false;
        }
        if (DATE_PATTERN.matcher(raw).find()) {
            return false;
        }
        if (PHONE_PATTERN.matcher(raw).matches()) {
            return false;
        }

        boolean hasLetter = LETTER_PATTERN.matcher(normalized).find();
        boolean hasDigit = DIGIT_PATTERN.matcher(normalized).find();
        if (!hasDigit) {
            return false;
        }

        if (candidate.type() == MatchType.OEM_SPACED && !allSegmentsContainDigit(candidate.raw())) {
            return false;
        }

        if (ONLY_DIGITS_PATTERN.matcher(normalized).matches()) {
            if (isPureYear(normalized)) {
                return false;
            }
            if (!candidate.type().allowsNumericOnly()) {
                return false;
            }
            if (PHONE_PATTERN.matcher(raw).find()) {
                return false;
            }
        } else if (!hasLetter) {
            return false;
        }

        int digits = countDigits(normalized);
        if (candidate.type() == MatchType.OEM_COMPACT && digits < 5) {
            return false;
        }
        if (candidate.type() == MatchType.OEM_SPACED && digits < 3) {
            return false;
        }
        return true;
    }

    private static boolean allSegmentsContainDigit(String raw) {
        String compact = DatasetTextHeuristics.compactWhitespace(raw).toUpperCase(Locale.ROOT);
        compact = LABEL_PREFIX_PATTERN.matcher(compact).replaceFirst("");
        String[] segments = compact.split("[\\s-]+");
        int segmentCount = 0;
        for (String segment : segments) {
            if (segment == null || segment.isBlank()) {
                continue;
            }
            segmentCount++;
            if (!DIGIT_PATTERN.matcher(segment).find()) {
                return false;
            }
        }
        return segmentCount >= 3;
    }

    private static boolean isPureYear(String token) {
        if (token == null || token.length() != 4 || !ONLY_DIGITS_PATTERN.matcher(token).matches()) {
            return false;
        }
        int year = Integer.parseInt(token);
        return year >= 1900 && year <= 2099;
    }

    private static int countDigits(String token) {
        int count = 0;
        for (int i = 0; i < token.length(); i++) {
            if (Character.isDigit(token.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    private enum MatchType {
        LABELED(true),
        AFTERMARKET(true),
        OEM_SPACED(false),
        OEM_COMPACT(false);

        private final boolean allowsNumericOnly;

        MatchType(boolean allowsNumericOnly) {
            this.allowsNumericOnly = allowsNumericOnly;
        }

        private boolean allowsNumericOnly() {
            return allowsNumericOnly;
        }
    }

    private record Candidate(
            int start,
            int end,
            int priority,
            MatchType type,
            String raw
    ) {
        private int length() {
            return Math.max(0, end - start);
        }
    }
}
