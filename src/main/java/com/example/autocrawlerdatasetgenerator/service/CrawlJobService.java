package com.example.autocrawlerdatasetgenerator.service;

import com.example.autocrawlerdatasetgenerator.model.CrawlJobDefinition;
import com.example.autocrawlerdatasetgenerator.model.CrawlJobRunRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Service
public class CrawlJobService {
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    public CrawlRequest resolveCrawlRequest(CrawlJobRunRequest runRequest) {
        return resolveJob(runRequest).request();
    }

    public ResolvedJob resolveJob(CrawlJobRunRequest runRequest) {
        if (runRequest == null) {
            throw new IllegalArgumentException("Missing job request.");
        }

        String yaml = readYaml(runRequest);
        if (yaml == null || yaml.isBlank()) {
            throw new IllegalArgumentException("No YAML job content provided.");
        }

        JsonNode root = parseYaml(yaml);
        CrawlRequest request = extractCrawlRequest(root);
        if (request == null) {
            throw new IllegalArgumentException("Could not resolve crawl request from YAML.");
        }

        applyAllowedDomains(root, request);
        return new ResolvedJob(extractJobName(root), request);
    }

    private String readYaml(CrawlJobRunRequest runRequest) {
        if (runRequest.getYaml() != null && !runRequest.getYaml().isBlank()) {
            return runRequest.getYaml();
        }
        if (runRequest.getJobPath() == null || runRequest.getJobPath().isBlank()) {
            return "";
        }
        try {
            Path path = Path.of(runRequest.getJobPath());
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to read job file: " + e.getMessage(), e);
        }
    }

    private JsonNode parseYaml(String yaml) {
        try {
            return yamlMapper.readTree(yaml);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid YAML: " + e.getMessage(), e);
        }
    }

    private CrawlRequest extractCrawlRequest(JsonNode root) {
        try {
            if (root == null || root.isNull()) {
                return null;
            }
            if (root.has("job") && root.get("job").isObject()) {
                JsonNode jobNode = root.get("job");
                if (jobNode.has("request") && jobNode.get("request").isObject()) {
                    return yamlMapper.convertValue(jobNode.get("request"), CrawlRequest.class);
                }
                CrawlJobDefinition job = yamlMapper.convertValue(jobNode, CrawlJobDefinition.class);
                return job.getRequest();
            }
            if (root.has("request") && root.get("request").isObject()) {
                return yamlMapper.convertValue(root.get("request"), CrawlRequest.class);
            }
            return yamlMapper.convertValue(root, CrawlRequest.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid crawl job request block: " + e.getMessage(), e);
        }
    }

    private void applyAllowedDomains(JsonNode root, CrawlRequest request) {
        JsonNode domainNode = findAllowedDomainsNode(root);
        if (domainNode == null || !domainNode.isArray()) {
            return;
        }
        List<String> allowedDomains = yamlMapper.convertValue(
                domainNode,
                new TypeReference<List<String>>() {
                }
        );
        if (allowedDomains == null || allowedDomains.isEmpty()) {
            return;
        }

        List<String> seeds = request.getSeeds();
        if (seeds == null || seeds.isEmpty()) {
            return;
        }

        seeds.removeIf(seed -> !matchesAnyDomain(seed, allowedDomains));
        request.setSameHostOnly(true);
    }

    private JsonNode findAllowedDomainsNode(JsonNode root) {
        if (root == null || root.isNull()) {
            return null;
        }
        if (root.has("allowedDomains")) {
            return root.get("allowedDomains");
        }
        if (root.has("job") && root.get("job").has("allowedDomains")) {
            return root.get("job").get("allowedDomains");
        }
        return null;
    }

    private boolean matchesAnyDomain(String seed, List<String> allowedDomains) {
        if (seed == null || seed.isBlank()) {
            return false;
        }
        String normalizedSeed = seed.toLowerCase();
        for (String allowed : allowedDomains) {
            if (allowed == null || allowed.isBlank()) {
                continue;
            }
            String token = allowed.trim().toLowerCase();
            if (normalizedSeed.contains("://" + token + "/")
                    || normalizedSeed.endsWith("://" + token)
                    || normalizedSeed.contains("://" + token + ":")
                    || normalizedSeed.contains("." + token + "/")
                    || normalizedSeed.contains("." + token + ":")) {
                return true;
            }
        }
        return false;
    }

    private static String extractJobName(JsonNode root) {
        if (root == null || root.isNull()) {
            return "job";
        }
        if (root.has("job") && root.get("job").has("name")) {
            String value = root.get("job").get("name").asText("");
            if (!value.isBlank()) {
                return value.trim();
            }
        }
        if (root.has("name")) {
            String value = root.get("name").asText("");
            if (!value.isBlank()) {
                return value.trim();
            }
        }
        return "job";
    }

    public record ResolvedJob(String jobName, CrawlRequest request) {
    }
}
