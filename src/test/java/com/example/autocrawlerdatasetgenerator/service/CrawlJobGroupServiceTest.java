package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlJobGroupResult;
import com.example.autocrawlerdatasetgenerator.model.CrawlJobRunRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CrawlJobGroupServiceTest {

    @Test
    void prepareSeedRequestsShouldIsolateStateAndOutputPerSeed() {
        CrawlJobService jobService = new CrawlJobService();
        CrawlService crawlService = mock(CrawlService.class);
        CrawlJobGroupService groupService = new CrawlJobGroupService(jobService, crawlService);

        CrawlJobRunRequest runRequest = new CrawlJobRunRequest();
        runRequest.setYaml("""
                job:
                  name: tudocelular-group
                  request:
                    terms: ["review"]
                    seeds:
                      - "https://www.tudocelular.com/celulares"
                      - "https://www.tudocelular.com/review"
                    datasetName: "tudocelular"
                    outputPath: "datasets/{dataset}-{version}.jsonl"
                    persistState: true
                    stateDir: ".crawler-state/tudocelular"
                    frontierSnapshotPath: ".crawler-state/tudocelular/frontier-state.json.gz"
                    rawStorageDir: "raw-pages"
                """);

        CrawlJobService.ResolvedJob resolved = jobService.resolveJob(runRequest);
        var prepared = groupService.prepareSeedRequests(resolved);

        assertEquals(2, prepared.size());

        CrawlRequest first = prepared.get(0).request();
        CrawlRequest second = prepared.get(1).request();

        assertEquals(1, first.getSeeds().size());
        assertEquals(1, second.getSeeds().size());
        assertFalse(first.getStateDir().equals(second.getStateDir()));
        assertFalse(first.getFrontierSnapshotPath().equals(second.getFrontierSnapshotPath()));
        assertTrue(first.getOutputPath().contains(prepared.get(0).seedHash()));
        assertTrue(second.getOutputPath().contains(prepared.get(1).seedHash()));
    }

    @Test
    void runExpandedShouldExecuteOneRunPerSeedAndReturnGroupResult() {
        CrawlJobService jobService = new CrawlJobService();
        CrawlService crawlService = mock(CrawlService.class);
        when(crawlService.run(any(CrawlRequest.class))).thenAnswer(invocation -> {
            CrawlRequest request = invocation.getArgument(0, CrawlRequest.class);
            String seed = request.getSeeds().isEmpty() ? "seed" : request.getSeeds().get(0);
            return CrawlResult.ok(
                    3,
                    9,
                    request.getOutputPath(),
                    Map.of("fetchedOk", 3L),
                    "run-" + seed.hashCode(),
                    request.getDatasetName(),
                    1
            );
        });

        CrawlJobGroupService groupService = new CrawlJobGroupService(jobService, crawlService);

        CrawlJobRunRequest runRequest = new CrawlJobRunRequest();
        runRequest.setYaml("""
                job:
                  name: my-job
                  request:
                    terms: ["review"]
                    seeds:
                      - "https://example.com/a"
                      - "https://example.com/b"
                    datasetName: "sample"
                """);

        CrawlJobGroupResult result = groupService.runExpanded(runRequest);

        assertTrue(result.ok());
        assertEquals("my-job", result.jobName());
        assertEquals(2, result.totalRuns());
        assertEquals(2, result.succeededRuns());
        assertEquals(0, result.failedRuns());
        assertTrue(result.jobGroupId() != null && !result.jobGroupId().isBlank());
        assertEquals(2, result.runs().size());
    }

    @Test
    void runExpandedShouldRejectJobWithoutSeeds() {
        CrawlJobService jobService = new CrawlJobService();
        CrawlService crawlService = mock(CrawlService.class);
        CrawlJobGroupService groupService = new CrawlJobGroupService(jobService, crawlService);

        CrawlJobRunRequest runRequest = new CrawlJobRunRequest();
        runRequest.setYaml("""
                job:
                  request:
                    terms: ["review"]
                    seeds: []
                """);

        assertThrows(IllegalArgumentException.class, () -> groupService.runExpanded(runRequest));
    }
}
