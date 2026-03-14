package com.example.autocrawlerdatasetgenerator.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

public class CrawlStats {
    private final LongAdder enqueued = new LongAdder();
    private final LongAdder dequeued = new LongAdder();
    private final LongAdder fetchedOk = new LongAdder();
    private final LongAdder fetchedFail = new LongAdder();
    private final LongAdder skippedVisited = new LongAdder();
    private final LongAdder skippedScope = new LongAdder();
    private final LongAdder skippedCompliance = new LongAdder();
    private final LongAdder skippedRobots = new LongAdder();
    private final LongAdder skippedBucket = new LongAdder();
    private final LongAdder skippedLimits = new LongAdder();
    private final LongAdder skippedAsset = new LongAdder();
    private final LongAdder skippedDupeContent = new LongAdder();
    private final LongAdder extractedPagesWithText = new LongAdder();
    private final LongAdder chunksWritten = new LongAdder();
    private final LongAdder robotsFetched = new LongAdder();
    private final LongAdder sitemapsFound = new LongAdder();
    private final LongAdder sitemapUrlsEnqueued = new LongAdder();
    private final Map<Integer, LongAdder> statuses = new ConcurrentHashMap<>();

    public void addEnqueued(int count) {
        if (count > 0) {
            enqueued.add(count);
        }
    }

    public void addSitemapsFound(int count) {
        if (count > 0) {
            sitemapsFound.add(count);
        }
    }

    public void addSitemapUrlsEnqueued(int count) {
        if (count > 0) {
            sitemapUrlsEnqueued.add(count);
        }
    }

    public void incrementDequeued() {
        dequeued.increment();
    }

    public void incrementFetchedOk() {
        fetchedOk.increment();
    }

    public void incrementFetchedFail() {
        fetchedFail.increment();
    }

    public void incrementSkippedVisited() {
        skippedVisited.increment();
    }

    public void incrementSkippedScope() {
        skippedScope.increment();
    }

    public void addSkippedScope(int count) {
        if (count > 0) {
            skippedScope.add(count);
        }
    }

    public void incrementSkippedCompliance() {
        skippedCompliance.increment();
    }

    public void incrementSkippedRobots() {
        skippedRobots.increment();
    }

    public void incrementSkippedBucket() {
        skippedBucket.increment();
    }

    public void incrementSkippedLimits() {
        skippedLimits.increment();
    }

    public void incrementSkippedAsset() {
        skippedAsset.increment();
    }

    public void addSkippedAsset(int count) {
        if (count > 0) {
            skippedAsset.add(count);
        }
    }

    public void incrementSkippedDupeContent() {
        skippedDupeContent.increment();
    }

    public void incrementExtractedPagesWithText() {
        extractedPagesWithText.increment();
    }

    public void incrementChunksWritten() {
        chunksWritten.increment();
    }

    public void incrementRobotsFetched() {
        robotsFetched.increment();
    }

    public void incrementStatus(int statusCode) {
        if (statusCode <= 0) {
            return;
        }
        statuses.computeIfAbsent(statusCode, key -> new LongAdder()).increment();
    }

    public long dequeued() {
        return dequeued.sum();
    }

    public Map<String, Long> toMap() {
        Map<String, Long> out = new LinkedHashMap<>();
        out.put("enqueued", enqueued.sum());
        out.put("dequeued", dequeued.sum());
        out.put("fetchedOk", fetchedOk.sum());
        out.put("fetchedFail", fetchedFail.sum());
        out.put("skippedVisited", skippedVisited.sum());
        out.put("skippedScope", skippedScope.sum());
        out.put("skippedCompliance", skippedCompliance.sum());
        out.put("skippedRobots", skippedRobots.sum());
        out.put("skippedBucket", skippedBucket.sum());
        out.put("skippedLimits", skippedLimits.sum());
        out.put("skippedAsset", skippedAsset.sum());
        out.put("skippedDupeContent", skippedDupeContent.sum());
        out.put("extractedPagesWithText", extractedPagesWithText.sum());
        out.put("chunksWritten", chunksWritten.sum());
        out.put("robotsFetched", robotsFetched.sum());
        out.put("sitemapsFound", sitemapsFound.sum());
        out.put("sitemapUrlsEnqueued", sitemapUrlsEnqueued.sum());

        Map<Integer, Long> sortedStatuses = new TreeMap<>();
        for (Map.Entry<Integer, LongAdder> entry : statuses.entrySet()) {
            sortedStatuses.put(entry.getKey(), entry.getValue().sum());
        }
        for (Map.Entry<Integer, Long> status : sortedStatuses.entrySet()) {
            out.put("status" + status.getKey(), status.getValue());
        }
        return out;
    }

    public String progressLine(int queueSize, int uniqueVisited) {
        return "progress: fetched=" + (fetchedOk.sum() + fetchedFail.sum())
                + " ok=" + fetchedOk.sum()
                + " fail=" + fetchedFail.sum()
                + " chunks=" + chunksWritten.sum()
                + " queue=" + queueSize
                + " uniqueVisited=" + uniqueVisited;
    }
}
