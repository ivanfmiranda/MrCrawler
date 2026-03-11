package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.DatasetCatalogCard;
import com.example.autocrawlerdatasetgenerator.model.DatasetCatalogDetail;
import com.example.autocrawlerdatasetgenerator.model.DatasetChangeSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetChunkSearchHit;
import com.example.autocrawlerdatasetgenerator.model.DatasetPageSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class DatasetCatalogService {
    private final CrawlMetadataService metadataService;
    private final long cacheTtlSeconds;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public DatasetCatalogService(
            CrawlMetadataService metadataService,
            @Value("${crawler.catalog.cache-ttl-seconds:60}") long cacheTtlSeconds
    ) {
        this.metadataService = metadataService;
        this.cacheTtlSeconds = Math.max(5L, cacheTtlSeconds);
    }

    public boolean isEnabled() {
        return metadataService.isEnabled();
    }

    public List<DatasetCatalogCard> listPublicCards(int limit) {
        if (!metadataService.isEnabled()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(500, limit));
        String cacheKey = "cards:" + safeLimit;
        Object cached = getCached(cacheKey);
        if (cached instanceof List<?> list) {
            @SuppressWarnings("unchecked")
            List<DatasetCatalogCard> typed = (List<DatasetCatalogCard>) list;
            return typed;
        }

        List<DatasetCatalogCard> cards = new ArrayList<>();
        for (DatasetSummary summary : metadataService.listDatasets()) {
            if (!isCatalogVisible(summary)) {
                continue;
            }
            List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(summary.datasetName());
            cards.add(toCard(summary, versions));
            if (cards.size() >= safeLimit) {
                break;
            }
        }
        putCache(cacheKey, List.copyOf(cards));
        return cards;
    }

    public Optional<DatasetCatalogDetail> detail(String datasetName, int sampleLimit) {
        if (!metadataService.isEnabled() || datasetName == null || datasetName.isBlank()) {
            return Optional.empty();
        }
        String normalizedName = datasetName.trim().toLowerCase(Locale.ROOT);
        int safeSampleLimit = Math.max(1, Math.min(100, sampleLimit));
        String cacheKey = "detail:" + normalizedName + ":" + safeSampleLimit;
        Object cached = getCached(cacheKey);
        if (cached instanceof DatasetCatalogDetail detail) {
            return Optional.of(detail);
        }

        DatasetSummary summary = metadataService.listDatasets().stream()
                .filter(ds -> ds != null && ds.datasetName().equalsIgnoreCase(normalizedName))
                .findFirst()
                .orElse(null);
        if (summary == null || !isCatalogVisible(summary)) {
            return Optional.empty();
        }

        List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(summary.datasetName());
        int latest = resolveLatestVersion(summary);
        if (latest <= 0) {
            DatasetCatalogDetail detail = new DatasetCatalogDetail(
                    toCard(summary, versions),
                    versions,
                    null,
                    List.of(),
                    List.of()
            );
            putCache(cacheKey, detail);
            return Optional.of(detail);
        }

        List<DatasetPageSummary> samplePages = metadataService.listDatasetPages(
                summary.datasetName(),
                latest,
                "",
                "",
                safeSampleLimit,
                0
        );
        List<DatasetChunkSearchHit> sampleChunks = metadataService.searchDatasetChunks(
                summary.datasetName(),
                latest,
                "",
                safeSampleLimit,
                0
        );
        DatasetChangeSummary changelog = null;
        Optional<Integer> previous = metadataService.previousDatasetVersion(summary.datasetName(), latest, true);
        if (previous.isEmpty()) {
            previous = metadataService.previousDatasetVersion(summary.datasetName(), latest, false);
        }
        if (previous.isPresent()) {
            changelog = metadataService.computeDatasetChanges(summary.datasetName(), previous.get(), latest, safeSampleLimit)
                    .orElse(null);
        }

        DatasetCatalogDetail detail = new DatasetCatalogDetail(
                toCard(summary, versions),
                versions,
                changelog,
                samplePages,
                sampleChunks
        );
        putCache(cacheKey, detail);
        return Optional.of(detail);
    }

    public Map<String, Object> healthSnapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", metadataService.isEnabled());
        out.put("cacheEntries", cache.size());
        out.put("cacheTtlSeconds", cacheTtlSeconds);
        out.put("generatedAt", Instant.now().toString());
        return out;
    }

    private static int resolveLatestVersion(DatasetSummary summary) {
        if (summary == null) {
            return 0;
        }
        if (summary.latestPublishedVersion() > 0) {
            return summary.latestPublishedVersion();
        }
        return Math.max(0, summary.latestVersion());
    }

    private static boolean isCatalogVisible(DatasetSummary summary) {
        if (summary == null) {
            return false;
        }
        String visibility = summary.visibility() == null
                ? "private"
                : summary.visibility().trim().toLowerCase(Locale.ROOT);
        return "public".equals(visibility) || "unlisted".equals(visibility);
    }

    private static DatasetCatalogCard toCard(DatasetSummary summary, List<DatasetVersionSummary> versions) {
        int latestVersion = resolveLatestVersion(summary);
        long samplePages = 0L;
        long sampleChunks = 0L;
        if (versions != null && !versions.isEmpty()) {
            for (DatasetVersionSummary version : versions) {
                if (version == null) {
                    continue;
                }
                if (version.datasetVersion() == latestVersion) {
                    samplePages = Math.max(0L, version.pagesFetched());
                    sampleChunks = Math.max(0L, version.chunksWritten());
                    break;
                }
            }
        }
        return new DatasetCatalogCard(
                summary.datasetName(),
                summary.description(),
                summary.domain(),
                summary.sourceAttribution(),
                summary.license(),
                summary.termsOfUseUrl(),
                summary.visibility(),
                summary.crawlFrequency(),
                freshness(summary.lastUpdate()),
                summary.latestVersion(),
                summary.latestPublishedVersion(),
                summary.qualityScore(),
                samplePages,
                sampleChunks,
                summary.lastUpdate()
        );
    }

    private Object getCached(String key) {
        CacheEntry entry = cache.get(key);
        if (entry == null) {
            return null;
        }
        if (Duration.between(entry.createdAt(), Instant.now()).getSeconds() > cacheTtlSeconds) {
            cache.remove(key);
            return null;
        }
        return entry.payload();
    }

    private void putCache(String key, Object value) {
        cache.put(key, new CacheEntry(value, Instant.now()));
    }

    private static String freshness(String iso) {
        if (iso == null || iso.isBlank()) {
            return "unknown";
        }
        try {
            long hours = Math.max(0L, Duration.between(Instant.parse(iso), Instant.now()).toHours());
            if (hours < 1) {
                return "updated <1h ago";
            }
            if (hours < 24) {
                return "updated " + hours + "h ago";
            }
            long days = hours / 24;
            return "updated " + days + "d ago";
        } catch (Exception e) {
            return "unknown";
        }
    }

    private record CacheEntry(Object payload, Instant createdAt) {
    }
}
