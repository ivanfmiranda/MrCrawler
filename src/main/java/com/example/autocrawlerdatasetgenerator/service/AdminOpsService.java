package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.AdminOpsSummary;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunEvent;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetOpsStatus;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetVersionSummary;
import com.example.autocrawlerdatasetgenerator.model.DeadLetterJobResult;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

@Service
public class AdminOpsService {
    private final CrawlMetadataService metadataService;
    private final JobQueueService jobQueueService;

    public AdminOpsService(CrawlMetadataService metadataService, JobQueueService jobQueueService) {
        this.metadataService = metadataService;
        this.jobQueueService = jobQueueService;
    }

    public AdminOpsSummary summary() {
        return summary(null, Set.of());
    }

    public List<DatasetOpsStatus> listDatasetStatus(int limit) {
        return listDatasetStatus(limit, Set.of());
    }

    public AdminOpsSummary summary(String tenantId, Set<String> allowedOwners) {
        Set<String> normalizedOwners = normalizeOwners(allowedOwners);
        long datasets = metadataService.isEnabled()
                ? listDatasetStatus(10_000, normalizedOwners).size()
                : 0L;

        Map<String, Long> runCounts;
        if (!metadataService.isEnabled()) {
            runCounts = Map.of();
        } else if (normalizedOwners.isEmpty()) {
            runCounts = metadataService.runStatusCounts();
        } else {
            runCounts = new TreeMap<>();
            for (CrawlRunSummary run : listRuns(null, null, 10_000, normalizedOwners)) {
                String status = normalizeStatus(run.status());
                runCounts.put(status, runCounts.getOrDefault(status, 0L) + 1L);
            }
        }

        long runsTotal = runCounts.values().stream().mapToLong(Long::longValue).sum();
        long runsRunning = runCounts.getOrDefault("RUNNING", 0L);
        long runsFailed = runCounts.getOrDefault("FAILED", 0L);

        long queued;
        long running;
        long deadLetter;
        long failed;
        if (tenantId == null || tenantId.isBlank()) {
            JobQueueService.QueueWorkerHealth queue = jobQueueService.workerHealth();
            queued = queue.queued();
            running = queue.running();
            deadLetter = queue.deadLetter();
            failed = queue.failed();
        } else {
            queued = jobQueueService.listJobs("QUEUED", 1000, tenantId).size();
            running = jobQueueService.listJobs("RUNNING", 1000, tenantId).size();
            failed = jobQueueService.listJobs("FAILED", 1000, tenantId).size();
            deadLetter = jobQueueService.listDeadLetterJobs(1000, tenantId, null).size();
        }

        return new AdminOpsSummary(
                datasets,
                runsTotal,
                runsRunning,
                runsFailed,
                queued,
                running,
                deadLetter,
                failed,
                runCounts
        );
    }

    public List<DatasetOpsStatus> listDatasetStatus(int limit, Set<String> allowedOwners) {
        if (!metadataService.isEnabled()) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(5000, limit));
        Set<String> normalizedOwners = normalizeOwners(allowedOwners);
        List<DatasetSummary> datasets = metadataService.listDatasets();
        List<DatasetOpsStatus> out = new ArrayList<>();
        for (int i = 0; i < datasets.size() && out.size() < safeLimit; i++) {
            DatasetSummary ds = datasets.get(i);
            if (!normalizedOwners.isEmpty() && !normalizedOwners.contains(normalizeOwner(ds.owner()))) {
                continue;
            }
            List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(ds.datasetName());
            DatasetVersionSummary latest = versions.isEmpty() ? null : versions.get(0);
            out.add(new DatasetOpsStatus(
                    ds.datasetName(),
                    ds.latestVersion(),
                    ds.latestPublishedVersion(),
                    latest == null ? "UNKNOWN" : normalizeStatus(latest.publishStatus()),
                    latest == null ? null : latest.publishReason(),
                    ds.qualityScore(),
                    ds.lastUpdate(),
                    freshnessHours(ds.lastUpdate())
            ));
        }
        return out;
    }

    public List<CrawlRunSummary> listRuns(String datasetName, String status, int limit) {
        return listRuns(datasetName, status, limit, Set.of());
    }

    public List<CrawlRunSummary> listRuns(String datasetName, String status, int limit, Set<String> allowedOwners) {
        if (!metadataService.isEnabled()) {
            return List.of();
        }
        Set<String> normalizedOwners = normalizeOwners(allowedOwners);
        if (normalizedOwners.isEmpty()) {
            return metadataService.listRuns(datasetName, status, limit);
        }
        Map<String, String> datasetOwner = new LinkedHashMap<>();
        for (DatasetSummary dataset : metadataService.listDatasets()) {
            if (dataset != null && dataset.datasetName() != null) {
                datasetOwner.put(dataset.datasetName().toLowerCase(Locale.ROOT), normalizeOwner(dataset.owner()));
            }
        }
        List<CrawlRunSummary> runs = metadataService.listRuns(datasetName, status, Math.max(limit, 2000));
        List<CrawlRunSummary> filtered = new ArrayList<>();
        for (CrawlRunSummary run : runs) {
            if (run == null) {
                continue;
            }
            String owner = datasetOwner.getOrDefault(run.datasetName().toLowerCase(Locale.ROOT), "");
            if (normalizedOwners.contains(owner)) {
                filtered.add(run);
                if (filtered.size() >= Math.max(1, Math.min(1000, limit))) {
                    break;
                }
            }
        }
        return filtered;
    }

    public List<CrawlRunEvent> runEvents(String runId, int limit) {
        if (!metadataService.isEnabled()) {
            return List.of();
        }
        return metadataService.listRunEvents(runId, limit);
    }

    public List<DeadLetterJobResult> deadLetterJobs(String tenantId, String jobType, int limit) {
        if (!jobQueueService.isEnabled()) {
            return List.of();
        }
        return jobQueueService.listDeadLetterJobs(limit, tenantId, jobType);
    }

    public Map<String, Object> datasetStatusPage(String datasetName) {
        return datasetStatusPage(datasetName, Set.of());
    }

    public Map<String, Object> datasetStatusPage(String datasetName, Set<String> allowedOwners) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!metadataService.isEnabled() || datasetName == null || datasetName.isBlank()) {
            return out;
        }
        Set<String> normalizedOwners = normalizeOwners(allowedOwners);
        String normalized = datasetName.trim().toLowerCase(Locale.ROOT);
        List<DatasetSummary> all = metadataService.listDatasets();
        DatasetSummary dataset = all.stream()
                .filter(d -> d.datasetName().equalsIgnoreCase(normalized))
                .findFirst()
                .orElse(null);
        if (dataset == null) {
            return out;
        }
        if (!normalizedOwners.isEmpty() && !normalizedOwners.contains(normalizeOwner(dataset.owner()))) {
            return out;
        }
        List<DatasetVersionSummary> versions = metadataService.listDatasetVersions(dataset.datasetName());
        DatasetVersionSummary latest = versions.isEmpty() ? null : versions.get(0);
        out.put("dataset", dataset);
        out.put("latestVersion", latest);
        out.put("versions", versions);
        out.put("freshnessHours", freshnessHours(dataset.lastUpdate()));
        return out;
    }

    private static Set<String> normalizeOwners(Set<String> owners) {
        if (owners == null || owners.isEmpty()) {
            return Set.of();
        }
        java.util.HashSet<String> out = new java.util.HashSet<>();
        for (String owner : owners) {
            String normalizedOwner = normalizeOwner(owner);
            if (!normalizedOwner.isBlank()) {
                out.add(normalizedOwner);
            }
        }
        return out;
    }

    private static String normalizeOwner(String owner) {
        if (owner == null || owner.isBlank()) {
            return "";
        }
        return owner.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "UNKNOWN";
        }
        return status.toUpperCase(Locale.ROOT);
    }

    private static long freshnessHours(String lastUpdateIso) {
        if (lastUpdateIso == null || lastUpdateIso.isBlank()) {
            return Long.MAX_VALUE;
        }
        try {
            Instant ts = Instant.parse(lastUpdateIso);
            return Math.max(0L, Duration.between(ts, Instant.now()).toHours());
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }
}
