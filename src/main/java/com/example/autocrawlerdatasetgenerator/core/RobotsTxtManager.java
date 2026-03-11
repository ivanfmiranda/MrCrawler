package com.example.autocrawlerdatasetgenerator.core;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RobotsTxtManager {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(4);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(6);
    private final String userAgentHeader;
    private final String normalizedUserAgent;
    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(CONNECT_TIMEOUT)
            .build();
    private final Map<String, HostRobotsPolicy> cacheByHost = new ConcurrentHashMap<>();

    public RobotsTxtManager(String userAgent) {
        String effective = (userAgent == null || userAgent.isBlank()) ? "*" : userAgent.trim();
        this.userAgentHeader = effective;
        this.normalizedUserAgent = effective.toLowerCase(Locale.ROOT);
    }

    public HostRobotsPolicy policyForUrl(String url, CrawlStats stats) {
        String hostRoot = hostRoot(url);
        if (hostRoot.isBlank()) {
            return HostRobotsPolicy.allowAll();
        }
        return cacheByHost.computeIfAbsent(hostRoot, key -> fetchAndParse(key, stats));
    }

    private HostRobotsPolicy fetchAndParse(String hostRoot, CrawlStats stats) {
        if (stats != null) {
            stats.incrementRobotsFetched();
        }

        String robotsUrl = hostRoot + "/robots.txt";
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(robotsUrl))
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", userAgentHeader)
                    .header("Accept", "text/plain, */*;q=0.5")
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return HostRobotsPolicy.allowAll();
            }
            return parseRobots(response.body());
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return HostRobotsPolicy.allowAll();
        } catch (Exception ignored) {
            return HostRobotsPolicy.allowAll();
        }
    }

    private HostRobotsPolicy parseRobots(String robotsBody) {
        if (robotsBody == null || robotsBody.isBlank()) {
            return HostRobotsPolicy.allowAll();
        }

        List<Group> groups = new ArrayList<>();
        Group current = null;

        String[] lines = robotsBody.split("\\R");
        for (String rawLine : lines) {
            if (rawLine == null) {
                continue;
            }
            String line = stripComment(rawLine).trim();
            if (line.isBlank()) {
                continue;
            }

            int idx = line.indexOf(':');
            if (idx <= 0) {
                continue;
            }
            String directive = line.substring(0, idx).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(idx + 1).trim();

            if (directive.equals("user-agent")) {
                if (current == null || current.hasRulesOrDelay()) {
                    current = new Group();
                    groups.add(current);
                }
                if (!value.isBlank()) {
                    current.userAgents.add(value.toLowerCase(Locale.ROOT));
                }
                continue;
            }

            if (current == null) {
                continue;
            }
            if (directive.equals("allow")) {
                String path = normalizeRulePath(value);
                if (!path.isBlank()) {
                    current.rules.add(new Rule(true, path));
                }
                continue;
            }
            if (directive.equals("disallow")) {
                String path = normalizeRulePath(value);
                if (!path.isBlank()) {
                    current.rules.add(new Rule(false, path));
                }
                continue;
            }
            if (directive.equals("crawl-delay")) {
                Integer delayMs = parseCrawlDelayMs(value);
                if (delayMs != null) {
                    current.crawlDelayMs = delayMs;
                }
            }
        }

        List<Group> selectedGroups = selectBestGroups(groups, normalizedUserAgent);
        if (selectedGroups.isEmpty()) {
            return HostRobotsPolicy.allowAll();
        }

        List<Rule> mergedRules = new ArrayList<>();
        Integer crawlDelayMs = null;
        for (Group group : selectedGroups) {
            mergedRules.addAll(group.rules);
            if (crawlDelayMs == null && group.crawlDelayMs != null) {
                crawlDelayMs = group.crawlDelayMs;
            }
        }
        return new HostRobotsPolicy(mergedRules, crawlDelayMs);
    }

    private static List<Group> selectBestGroups(List<Group> groups, String userAgent) {
        int bestSpecificity = -1;
        List<Group> selected = new ArrayList<>();
        for (Group group : groups) {
            int specificity = group.matchSpecificity(userAgent);
            if (specificity < 0) {
                continue;
            }
            if (specificity > bestSpecificity) {
                bestSpecificity = specificity;
                selected.clear();
                selected.add(group);
            } else if (specificity == bestSpecificity) {
                selected.add(group);
            }
        }
        return selected;
    }

    private static Integer parseCrawlDelayMs(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            double seconds = Double.parseDouble(value.trim());
            if (seconds < 0d) {
                return null;
            }
            long millis = Math.round(seconds * 1000d);
            if (millis > Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
            return (int) millis;
        } catch (Exception e) {
            return null;
        }
    }

    private static String normalizeRulePath(String rawPath) {
        if (rawPath == null) {
            return "";
        }
        String path = rawPath.trim();
        if (path.isBlank()) {
            return "";
        }
        int queryIdx = path.indexOf('?');
        if (queryIdx >= 0) {
            path = path.substring(0, queryIdx);
        }
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        return path;
    }

    private static String stripComment(String line) {
        int commentIndex = line.indexOf('#');
        if (commentIndex < 0) {
            return line;
        }
        return line.substring(0, commentIndex);
    }

    private static String hostRoot(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (scheme.isBlank() || host.isBlank()) {
                return "";
            }
            int port = uri.getPort();
            String authority = port < 0 ? host : host + ":" + port;
            return scheme + "://" + authority;
        } catch (Exception e) {
            return "";
        }
    }

    private static String pathOf(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (path == null || path.isBlank()) {
                return "/";
            }
            return path;
        } catch (Exception e) {
            return "/";
        }
    }

    private static class Group {
        private final List<String> userAgents = new ArrayList<>();
        private final List<Rule> rules = new ArrayList<>();
        private Integer crawlDelayMs;

        boolean hasRulesOrDelay() {
            return !rules.isEmpty() || crawlDelayMs != null;
        }

        int matchSpecificity(String ua) {
            int best = -1;
            for (String token : userAgents) {
                String normalized = token.trim().toLowerCase(Locale.ROOT);
                if (normalized.isBlank()) {
                    continue;
                }
                if (normalized.equals("*")) {
                    best = Math.max(best, 0);
                    continue;
                }
                if (ua.contains(normalized)) {
                    best = Math.max(best, normalized.length());
                }
            }
            return best;
        }
    }

    private record Rule(boolean allow, String pathPrefix) {
    }

    public static class HostRobotsPolicy {
        private static final HostRobotsPolicy ALLOW_ALL = new HostRobotsPolicy(List.of(), null);
        private final List<Rule> rules;
        private final Integer crawlDelayMs;

        private HostRobotsPolicy(List<Rule> rules, Integer crawlDelayMs) {
            this.rules = List.copyOf(rules);
            this.crawlDelayMs = crawlDelayMs;
        }

        public static HostRobotsPolicy allowAll() {
            return ALLOW_ALL;
        }

        public boolean isAllowed(String url) {
            String path = pathOf(url);
            Rule best = null;
            int bestLen = -1;

            for (Rule rule : rules) {
                String prefix = rule.pathPrefix();
                if (!path.startsWith(prefix)) {
                    continue;
                }
                int len = prefix.length();
                if (len > bestLen) {
                    bestLen = len;
                    best = rule;
                    continue;
                }
                if (len == bestLen && best != null && rule.allow() && !best.allow()) {
                    best = rule;
                }
            }

            return best == null || best.allow();
        }

        public Integer crawlDelayMs() {
            return crawlDelayMs;
        }
    }
}
