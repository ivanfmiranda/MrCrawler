package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.core.PageFetcher;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class CrawlerMetrics {
    private final MeterRegistry registry;
    private final Counter jobsStarted;
    private final Counter jobsSucceeded;
    private final Counter jobsFailed;
    private final Counter fetchOk;
    private final Counter fetchFail;
    private final Counter dupeContent;
    private final Counter chunksWritten;
    private final Counter extractProcessed;

    private final AtomicInteger activeJobs = new AtomicInteger(0);
    private final AtomicInteger queueDepth = new AtomicInteger(0);
    private final AtomicInteger uniqueVisited = new AtomicInteger(0);
    private final AtomicLong dupeNumerator = new AtomicLong(0);
    private final AtomicLong dupeDenominator = new AtomicLong(0);
    private final AtomicReference<Double> duplicateRatio = new AtomicReference<>(0.0d);

    private final Map<Integer, Counter> statusCounters = new ConcurrentHashMap<>();
    private final Map<String, Counter> hostStatusCounters = new ConcurrentHashMap<>();
    private final Map<String, Timer> hostLatencyTimers = new ConcurrentHashMap<>();
    private final Timer fetchLatencyAll;
    private final Timer extractLatencyAll;
    private final Timer exportLatencyAll;

    public CrawlerMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.jobsStarted = registry.counter("crawler.jobs.started.total");
        this.jobsSucceeded = registry.counter("crawler.jobs.succeeded.total");
        this.jobsFailed = registry.counter("crawler.jobs.failed.total");
        this.fetchOk = registry.counter("crawler.fetch.ok.total");
        this.fetchFail = registry.counter("crawler.fetch.fail.total");
        this.dupeContent = registry.counter("crawler.content.duplicate.total");
        this.chunksWritten = registry.counter("crawler.chunks.written.total");
        this.extractProcessed = registry.counter("crawler.extract.processed.total");
        this.fetchLatencyAll = registry.timer("crawler.fetch.latency", "scope", "all");
        this.extractLatencyAll = registry.timer("crawler.extract.latency", "scope", "all");
        this.exportLatencyAll = registry.timer("crawler.export.latency", "scope", "all");

        Gauge.builder("crawler.jobs.active", activeJobs, AtomicInteger::get).register(registry);
        Gauge.builder("crawler.frontier.queue.depth", queueDepth, AtomicInteger::get).register(registry);
        Gauge.builder("crawler.visited.unique", uniqueVisited, AtomicInteger::get).register(registry);
        Gauge.builder("crawler.duplicate.ratio", duplicateRatio, AtomicReference::get).register(registry);
    }

    public void jobStarted() {
        jobsStarted.increment();
        activeJobs.incrementAndGet();
    }

    public void jobFinished(boolean success) {
        if (success) {
            jobsSucceeded.increment();
        } else {
            jobsFailed.increment();
        }
        activeJobs.updateAndGet(current -> Math.max(0, current - 1));
    }

    public void updateQueueDepth(int value) {
        queueDepth.set(Math.max(0, value));
    }

    public void updateUniqueVisited(int value) {
        uniqueVisited.set(Math.max(0, value));
    }

    public void recordFetch(String url, PageFetcher.FetchResult fetch) {
        if (fetch.success()) {
            fetchOk.increment();
        } else {
            fetchFail.increment();
        }

        if (fetch.statusCode() > 0) {
            statusCounters.computeIfAbsent(fetch.statusCode(), this::newStatusCounter).increment();
            String host = normalizeHost(url);
            hostStatusCounters.computeIfAbsent(host + "|" + fetch.statusCode(), key -> newHostStatusCounter(host, fetch.statusCode()))
                    .increment();
        }

        long latencyMs = Math.max(0L, fetch.latencyMs());
        fetchLatencyAll.record(latencyMs, TimeUnit.MILLISECONDS);

        String host = normalizeHost(url);
        hostLatencyTimers.computeIfAbsent(host, this::newHostLatencyTimer)
                .record(latencyMs, TimeUnit.MILLISECONDS);
    }

    public void recordExtractLatency(long latencyMs) {
        long bounded = Math.max(0L, latencyMs);
        extractProcessed.increment();
        extractLatencyAll.record(bounded, TimeUnit.MILLISECONDS);
    }

    public void recordExportLatency(long latencyMs) {
        long bounded = Math.max(0L, latencyMs);
        exportLatencyAll.record(bounded, TimeUnit.MILLISECONDS);
    }

    public void recordDuplicateContent() {
        dupeContent.increment();
        long duplicates = dupeNumerator.incrementAndGet();
        long base = Math.max(1L, dupeDenominator.get());
        duplicateRatio.set(duplicates / (double) base);
    }

    public void recordContentCandidate() {
        long total = dupeDenominator.incrementAndGet();
        long duplicates = dupeNumerator.get();
        duplicateRatio.set(duplicates / (double) Math.max(1L, total));
    }

    public void recordChunkWritten() {
        chunksWritten.increment();
    }

    public void incrementCounter(String metricName) {
        registry.counter(metricName).increment();
    }

    public void incrementCounter(String metricName, double amount) {
        if (amount <= 0) {
            return;
        }
        registry.counter(metricName).increment(amount);
    }

    private Counter newStatusCounter(int status) {
        return Counter.builder("crawler.fetch.status.total")
                .tag("code", String.valueOf(status))
                .register(registry);
    }

    private Timer newHostLatencyTimer(String host) {
        return Timer.builder("crawler.fetch.host.latency")
                .tag("host", host)
                .register(registry);
    }

    private Counter newHostStatusCounter(String host, int status) {
        return Counter.builder("crawler.fetch.host.status.total")
                .tag("host", host)
                .tag("code", String.valueOf(status))
                .register(registry);
    }

    private static String normalizeHost(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return "unknown";
            }
            return host.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "unknown";
        }
    }
}
