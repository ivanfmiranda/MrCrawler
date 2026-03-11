package com.autocrawler.catalogconsumer.cli;

import com.autocrawler.catalogconsumer.CatalogConsumerApplication;
import com.autocrawler.catalogconsumer.domain.enums.DatasetMode;
import com.autocrawler.catalogconsumer.dto.ImportRequestDto;
import com.autocrawler.catalogconsumer.dto.ImportRunDto;
import com.autocrawler.catalogconsumer.service.CatalogQueryService;
import com.autocrawler.catalogconsumer.service.ImportOrchestratorService;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.HashMap;
import java.util.Map;

public class ImportDatasetCli {
    public static void main(String[] args) {
        Map<String, String> params = parseArgs(args);
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(CatalogConsumerApplication.class)
                .web(WebApplicationType.NONE)
                .run(args)) {
            ImportOrchestratorService orchestrator = context.getBean(ImportOrchestratorService.class);
            CatalogQueryService queryService = context.getBean(CatalogQueryService.class);
            ImportRequestDto request = new ImportRequestDto();
            request.setInputPath(required(params, "input"));
            request.setDatasetName(required(params, "datasetName"));
            request.setDatasetVersion(Integer.parseInt(required(params, "version")));
            request.setMode("CATALOG".equalsIgnoreCase(params.getOrDefault("mode", "DISCOVER")) ? DatasetMode.CATALOG : DatasetMode.DISCOVER);
            request.setTarget(params.getOrDefault("target", "marketplace-ml"));
            request.setPersistRawRecords(Boolean.parseBoolean(params.getOrDefault("persistRaw", "true")));
            request.setSampleLimit(Integer.parseInt(params.getOrDefault("sampleLimit", "0")));

            ImportRunDto run = orchestrator.runSynchronously(request);
            System.out.println("Run ID: " + run.id());
            System.out.println("Status: " + run.status());
            System.out.println("Rows In: " + run.recordsParsed());
            System.out.println("Rows Out Ready/All: " + run.rowsOutReady() + "/" + run.rowsOutAll());
            var metrics = queryService.latestMetrics();
            System.out.println("Gate completeDimensionsRate: " + metrics.completeDimensionsRate());
            System.out.println("Gate usefulCodeRate: " + metrics.usefulCodeRate());
            System.out.println("Gate productReadyRate: " + metrics.productReadyRate());
            System.out.println("Top reject reasons: " + metrics.topReasons());
            if (run.errorMessage() != null && !run.errorMessage().isBlank()) {
                System.out.println("Error: " + run.errorMessage());
            }
        }
    }

    private static String required(Map<String, String> params, String key) {
        String value = params.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required argument --" + key);
        }
        return value;
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> values = new HashMap<>();
        for (String arg : args) {
            if (arg == null || !arg.startsWith("--")) {
                continue;
            }
            int idx = arg.indexOf('=');
            if (idx <= 2 || idx == arg.length() - 1) {
                continue;
            }
            values.put(arg.substring(2, idx), arg.substring(idx + 1));
        }
        return values;
    }
}
