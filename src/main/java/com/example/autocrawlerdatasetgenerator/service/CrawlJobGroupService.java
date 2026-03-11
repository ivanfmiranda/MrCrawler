package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlJobGroupResult;
import com.example.autocrawlerdatasetgenerator.model.CrawlJobRunRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class CrawlJobGroupService {
    private static final String SEED_SLUG_TOKEN = "{seedSlug}";
    private static final String SEED_HASH_TOKEN = "{seedHash}";

    private final CrawlJobService crawlJobService;
    private final CrawlService crawlService;
    private final ObjectMapper mapper = new ObjectMapper();

    public CrawlJobGroupService(CrawlJobService crawlJobService, CrawlService crawlService) {
        this.crawlJobService = crawlJobService;
        this.crawlService = crawlService;
    }

    public CrawlJobGroupResult runExpanded(CrawlJobRunRequest runRequest) {
        CrawlJobService.ResolvedJob resolvedJob = crawlJobService.resolveJob(runRequest);
        List<PreparedSeedRequest> prepared = prepareSeedRequests(resolvedJob);
        if (prepared.isEmpty()) {
            throw new IllegalArgumentException("Job has no valid seeds to expand.");
        }

        String jobGroupId = UUID.randomUUID().toString();
        List<CrawlJobGroupResult.SeedRunResult> runs = new ArrayList<>();
        int succeeded = 0;

        for (PreparedSeedRequest seedRequest : prepared) {
            CrawlResult result;
            try {
                result = crawlService.run(seedRequest.request());
            } catch (Exception e) {
                result = CrawlResult.error(0, 0, seedRequest.request().getOutputPath(), e.getMessage(), Map.of());
            }

            if (result.ok()) {
                succeeded++;
            }
            runs.add(new CrawlJobGroupResult.SeedRunResult(
                    seedRequest.seed(),
                    seedRequest.seedSlug(),
                    seedRequest.seedHash(),
                    result.ok(),
                    result.pagesFetched(),
                    result.chunksWritten(),
                    result.outputPath(),
                    result.error(),
                    result.runId(),
                    result.datasetName(),
                    result.datasetVersion(),
                    result.stats()
            ));
        }

        int total = runs.size();
        int failed = total - succeeded;
        return new CrawlJobGroupResult(
                failed == 0,
                jobGroupId,
                resolvedJob.jobName(),
                total,
                succeeded,
                failed,
                failed == 0 ? null : "One or more seed runs failed.",
                runs
        );
    }

    List<PreparedSeedRequest> prepareSeedRequests(CrawlJobService.ResolvedJob resolvedJob) {
        if (resolvedJob == null || resolvedJob.request() == null) {
            return List.of();
        }

        CrawlRequest template = resolvedJob.request();
        List<String> seeds = normalizeSeeds(template.getSeeds());
        if (seeds.isEmpty()) {
            return List.of();
        }

        List<PreparedSeedRequest> out = new ArrayList<>();
        for (String seed : seeds) {
            String seedHash = shortHash(seed);
            String seedSlug = seedSlug(seed, seedHash);
            CrawlRequest perSeed = cloneRequest(template);
            perSeed.setSeeds(List.of(seed));
            String datasetKey = perSeed.getDatasetKey() == null ? "" : perSeed.getDatasetKey().trim();
            if (datasetKey.isBlank()) {
                perSeed.setStateNamespaceMode("SEED_HASH");
                perSeed.setStateDir(isolateStateDir(template.getStateDir(), seedHash, seedSlug));
                perSeed.setFrontierSnapshotPath(isolateSnapshotPath(template.getFrontierSnapshotPath(), seedHash, seedSlug));
            } else {
                perSeed.setStateNamespaceMode("DATASET");
            }
            perSeed.setOutputPath(isolateOutputPath(template.getOutputPath(), seedHash, seedSlug));
            perSeed.setRawStorageDir(isolateRawStorageDir(template.getRawStorageDir(), seedHash, seedSlug));
            if (perSeed.getDatasetName() != null && !perSeed.getDatasetName().isBlank()) {
                perSeed.setDatasetName(applyTokens(perSeed.getDatasetName(), seedHash, seedSlug));
            }
            if (perSeed.getDatasetKey() != null && !perSeed.getDatasetKey().isBlank()) {
                perSeed.setDatasetKey(applyTokens(perSeed.getDatasetKey(), seedHash, seedSlug));
            }
            out.add(new PreparedSeedRequest(seed, seedSlug, seedHash, perSeed));
        }
        return out;
    }

    private CrawlRequest cloneRequest(CrawlRequest template) {
        return mapper.convertValue(template, CrawlRequest.class);
    }

    private static List<String> normalizeSeeds(List<String> seeds) {
        if (seeds == null || seeds.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String seed : seeds) {
            if (seed == null) {
                continue;
            }
            String normalized = seed.trim();
            if (!normalized.isBlank()) {
                unique.add(normalized);
            }
        }
        return new ArrayList<>(unique);
    }

    private static String isolateOutputPath(String value, String seedHash, String seedSlug) {
        String base = (value == null || value.isBlank()) ? "dataset.jsonl" : value.trim();
        String tokenized = applyTokens(base, seedHash, seedSlug);
        if (!tokenized.equals(base)) {
            return tokenized;
        }
        return appendSuffixBeforeExtension(base, "-" + seedSlug + "-" + seedHash);
    }

    private static String isolateStateDir(String value, String seedHash, String seedSlug) {
        String base = (value == null || value.isBlank()) ? ".crawler-state" : value.trim();
        String tokenized = applyTokens(base, seedHash, seedSlug);
        if (!tokenized.equals(base)) {
            return tokenized;
        }
        if (base.endsWith("/") || base.endsWith("\\")) {
            return base + seedHash;
        }
        return base + "/" + seedHash;
    }

    private static String isolateSnapshotPath(String value, String seedHash, String seedSlug) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String base = value.trim();
        String tokenized = applyTokens(base, seedHash, seedSlug);
        if (!tokenized.equals(base)) {
            return tokenized;
        }
        return appendSuffixBeforeExtension(base, "-" + seedHash);
    }

    private static String isolateRawStorageDir(String value, String seedHash, String seedSlug) {
        if (value == null || value.isBlank()) {
            return value == null ? "" : value;
        }
        String base = value.trim();
        String tokenized = applyTokens(base, seedHash, seedSlug);
        if (!tokenized.equals(base)) {
            return tokenized;
        }
        if (base.endsWith("/") || base.endsWith("\\")) {
            return base + seedSlug;
        }
        return base + "/" + seedSlug;
    }

    private static String applyTokens(String value, String seedHash, String seedSlug) {
        return value.replace(SEED_HASH_TOKEN, seedHash)
                .replace(SEED_SLUG_TOKEN, seedSlug);
    }

    private static String appendSuffixBeforeExtension(String path, String suffix) {
        int dot = path.lastIndexOf('.');
        if (dot <= 0 || dot < path.lastIndexOf('/') || dot < path.lastIndexOf('\\')) {
            return path + suffix;
        }
        return path.substring(0, dot) + suffix + path.substring(dot);
    }

    private static String shortHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.substring(0, 12);
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static String seedSlug(String seed, String fallback) {
        String candidate = seed;
        try {
            URI uri = URI.create(seed);
            String host = uri.getHost() == null ? "" : uri.getHost();
            String path = uri.getPath() == null ? "" : uri.getPath();
            candidate = host + "-" + path;
        } catch (Exception ignored) {
        }
        String normalized = candidate.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+", "")
                .replaceAll("-+$", "");
        if (normalized.isBlank()) {
            return "seed-" + fallback;
        }
        if (normalized.length() > 48) {
            return normalized.substring(0, 48);
        }
        return normalized;
    }

    record PreparedSeedRequest(String seed, String seedSlug, String seedHash, CrawlRequest request) {
    }
}
