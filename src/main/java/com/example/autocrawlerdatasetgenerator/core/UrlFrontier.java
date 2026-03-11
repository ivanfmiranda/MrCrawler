package com.example.autocrawlerdatasetgenerator.core;

import java.net.URI;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;

public class UrlFrontier {
    private final PriorityQueue<QueueItem> queue = new PriorityQueue<>();
    private final Set<String> queued = new HashSet<>();
    private final int maxDepth;
    private final UrlCanonicalizer canonicalizer;
    private final ScopePolicy scopePolicy;
    private long sequence = 0L;

    public UrlFrontier(int maxDepth, UrlCanonicalizer canonicalizer, ScopePolicy scopePolicy) {
        this.maxDepth = maxDepth;
        this.canonicalizer = canonicalizer;
        this.scopePolicy = scopePolicy;
    }

    public EnqueueResult addSeedUrls(List<String> seeds) {
        return enqueueUrls(seeds, 0, QueueSource.SEED);
    }

    public EnqueueResult addSitemapUrls(Set<String> sitemapUrls) {
        return enqueueUrls(sitemapUrls, 0, QueueSource.SITEMAP);
    }

    public boolean hasNext() {
        return !queue.isEmpty();
    }

    public QueueItem next() {
        return queue.poll();
    }

    public int size() {
        return queue.size();
    }

    public FrontierSnapshot snapshot() {
        List<QueueItemState> states = new ArrayList<>();
        for (QueueItem item : queue) {
            states.add(new QueueItemState(
                    item.url(),
                    item.depth(),
                    item.source().name(),
                    item.priority(),
                    item.sequence()
            ));
        }
        return new FrontierSnapshot(states, new HashSet<>(queued), sequence);
    }

    public void restore(FrontierSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }

        queue.clear();
        queued.clear();
        sequence = Math.max(0L, snapshot.sequence());

        if (snapshot.queuedUrls() != null) {
            queued.addAll(snapshot.queuedUrls());
        }
        if (snapshot.queueItems() == null) {
            return;
        }

        for (QueueItemState state : snapshot.queueItems()) {
            if (state == null || state.url() == null || state.url().isBlank()) {
                continue;
            }
            QueueSource source;
            try {
                source = QueueSource.valueOf(state.source());
            } catch (Exception e) {
                source = QueueSource.LINK;
            }
            queue.add(new QueueItem(
                    state.url(),
                    Math.max(0, state.depth()),
                    source,
                    state.priority(),
                    state.sequence()
            ));
            queued.add(state.url());
            sequence = Math.max(sequence, state.sequence() + 1L);
        }
    }

    public EnqueueResult pushLinks(int currentDepth, Set<String> links) {
        int nextDepth = currentDepth + 1;
        if (nextDepth > maxDepth) {
            return EnqueueResult.empty();
        }
        return enqueueUrls(links, nextDepth, QueueSource.LINK);
    }

    private EnqueueResult enqueueUrls(Iterable<String> urls, int depth, QueueSource source) {
        if (urls == null) {
            return EnqueueResult.empty();
        }

        int enqueuedCount = 0;
        int skippedAsset = 0;
        int skippedScope = 0;

        for (String url : urls) {
            UrlCanonicalizer.CanonicalizationResult canonicalization = canonicalizer.canonicalizeDetailed(url);
            if (!canonicalization.accepted()) {
                if (canonicalization.reason() == UrlCanonicalizer.Reason.BLOCKED_ASSET) {
                    skippedAsset++;
                } else if (canonicalization.reason() == UrlCanonicalizer.Reason.PAGINATION_TRAP) {
                    skippedScope++;
                }
                continue;
            }
            String canonicalUrl = canonicalization.canonicalUrl();
            if (!scopePolicy.isAllowed(canonicalUrl)) {
                skippedScope++;
                continue;
            }
            if (!queued.add(canonicalUrl)) {
                continue;
            }
            int priority = computePriority(canonicalUrl, depth, source);
            queue.add(new QueueItem(canonicalUrl, depth, source, priority, sequence++));
            enqueuedCount++;
        }

        return new EnqueueResult(enqueuedCount, skippedAsset, skippedScope);
    }

    private static int computePriority(String canonicalUrl, int depth, QueueSource source) {
        int sourceScore;
        if (source == QueueSource.SEED) {
            sourceScore = 0;
        } else if (source == QueueSource.SITEMAP) {
            sourceScore = 5;
        } else {
            sourceScore = 20;
        }

        String path = pathOf(canonicalUrl);
        int depthScore = depth * 15;
        int detailScore = Math.min(10, pathSegmentCount(path));
        int hubBonus = isHubPath(path) ? -5 : 0;
        return sourceScore + depthScore + detailScore + hubBonus;
    }

    private static boolean isHubPath(String path) {
        String normalized = path.toLowerCase(Locale.ROOT);
        return normalized.equals("/")
                || normalized.endsWith("/index")
                || normalized.endsWith("/index.html")
                || normalized.endsWith("/sitemap")
                || normalized.contains("/category")
                || normalized.contains("/docs")
                || normalized.contains("/wiki");
    }

    private static int pathSegmentCount(String path) {
        if (path == null || path.isBlank() || path.equals("/")) {
            return 0;
        }
        int count = 0;
        String[] parts = path.split("/");
        for (String part : parts) {
            if (!part.isBlank()) {
                count++;
            }
        }
        return count;
    }

    private static String pathOf(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            return (path == null || path.isBlank()) ? "/" : path;
        } catch (Exception e) {
            return "/";
        }
    }

    public enum QueueSource {
        SEED,
        SITEMAP,
        LINK
    }

    public record EnqueueResult(int enqueued, int skippedAsset, int skippedScope) {
        public static EnqueueResult empty() {
            return new EnqueueResult(0, 0, 0);
        }
    }

    public record FrontierSnapshot(
            List<QueueItemState> queueItems,
            Set<String> queuedUrls,
            long sequence
    ) {
    }

    public record QueueItemState(
            String url,
            int depth,
            String source,
            int priority,
            long sequence
    ) {
    }

    public record QueueItem(
            String url,
            int depth,
            QueueSource source,
            int priority,
            long sequence
    ) implements Comparable<QueueItem> {
        @Override
        public int compareTo(QueueItem other) {
            int byPriority = Integer.compare(this.priority, other.priority);
            if (byPriority != 0) {
                return byPriority;
            }
            return Long.compare(this.sequence, other.sequence);
        }
    }
}
