package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.DedupeCoordinator;
import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.DedupeScope;
import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.HashDedupeStrategy;
import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.MinHashDedupeStrategy;
import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.PerTypeDedupeCoordinator;
import com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.SimHashDedupeStrategy;
import com.example.autocrawlerdatasetgenerator.normalization.core.interfaces.NormalizationProfile;
import com.example.autocrawlerdatasetgenerator.normalization.core.scoring.WeightedConfidenceScorer;
import com.example.autocrawlerdatasetgenerator.service.CrawlerMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

@Service
public class NormalizationEngine {
    private static final Logger log = LoggerFactory.getLogger(NormalizationEngine.class);
    private final NormalizationProperties properties;
    private final Map<String, NormalizationProfile> profilesById;
    private final NormalizationLlmGuardService llmGuardService;
    private final CrawlerMetrics metrics;
    private final DedupeCoordinator globalDedupeCoordinator;

    public NormalizationEngine(
            NormalizationProperties properties,
            List<NormalizationProfile> profiles
    ) {
        this(properties, profiles, new NormalizationLlmGuardService(properties), null);
    }

    @Autowired
    public NormalizationEngine(
            NormalizationProperties properties,
            List<NormalizationProfile> profiles,
            NormalizationLlmGuardService llmGuardService,
            CrawlerMetrics metrics
    ) {
        this.properties = properties;
        this.llmGuardService = llmGuardService;
        this.metrics = metrics;
        this.profilesById = new LinkedHashMap<>();
        if (profiles != null) {
            for (NormalizationProfile profile : profiles) {
                if (profile == null || profile.id() == null || profile.id().isBlank()) {
                    continue;
                }
                profilesById.put(profile.id().trim().toLowerCase(Locale.ROOT), profile);
            }
        }
        this.globalDedupeCoordinator = new PerTypeDedupeCoordinator("global", strategyFactories("global"));
    }

    public NormalizationResult normalize(NormalizationInput input) {
        return normalize(properties.getProfile(), properties.getExtractors(), List.of(input));
    }

    public NormalizationResult normalize(String profileId, List<String> extractors, NormalizationInput input) {
        return normalize(profileId, extractors, List.of(input));
    }

    public NormalizationResult normalize(String profileId, List<String> extractors, List<NormalizationInput> inputs) {
        long startedNanos = System.nanoTime();
        String profileKey = normalize(profileId);
        String resolvedProfile = profileKey.isBlank() ? normalize(properties.getProfile()) : profileKey;
        String dedupeScope = resolveDedupeScope().name().toLowerCase(Locale.ROOT);
        List<String> extractorsList = normalizeExtractorList(extractors);
        String configFingerprint = fingerprint(resolvedProfile, extractorsList, dedupeScope);

        if (!properties.isEnabled()) {
            return disabledResult(resolvedProfile, dedupeScope, configFingerprint);
        }

        NormalizationProfile profile = profilesById.get(resolvedProfile);
        if (profile == null) {
            return profileMissingResult(resolvedProfile, dedupeScope, configFingerprint);
        }

        DedupeCoordinator dedupeCoordinator = dedupeCoordinator();
        Set<String> enabledExtractors = new LinkedHashSet<>(extractorsList);
        List<String> availableExtractorIds = availableExtractorIds(profile);
        Set<String> selectedExtractorIds = selectedExtractorIds(availableExtractorIds, enabledExtractors);

        log.info(
                "normalization_engine_request profile={} inputsTotal={} configuredExtractors={} availableExtractorsCount={} selectedExtractorsCount={} selectedExtractors={} dedupeScope={} configFingerprint={}",
                resolvedProfile,
                inputs == null ? 0 : inputs.size(),
                extractorsList,
                availableExtractorIds.size(),
                selectedExtractorIds.size(),
                selectedExtractorIds,
                dedupeScope,
                configFingerprint
        );

        if (availableExtractorIds.isEmpty()) {
            log.warn("normalization_engine_no_available_extractors profile={} configFingerprint={}", resolvedProfile, configFingerprint);
        } else if (!enabledExtractors.isEmpty() && selectedExtractorIds.isEmpty()) {
            log.warn(
                    "normalization_engine_no_selected_extractors profile={} configuredExtractors={} availableExtractors={} configFingerprint={}",
                    resolvedProfile,
                    enabledExtractors,
                    availableExtractorIds,
                    configFingerprint
            );
        }

        NormalizationPipeline pipeline = new NormalizationPipeline(
                new WeightedConfidenceScorer(),
                llmGuardService
        );
        NormalizationResult result = pipeline.run(
                profile,
                inputs == null ? List.of() : inputs,
                enabledExtractors,
                dedupeCoordinator,
                normalize(properties.getCodeVersion()),
                configFingerprint
        );
        recordMetrics(result, startedNanos);
        return result;
    }

    public List<String> availableProfiles() {
        return new ArrayList<>(profilesById.keySet());
    }

    private DedupeCoordinator dedupeCoordinator() {
        DedupeScope scope = resolveDedupeScope();
        if (scope == DedupeScope.GLOBAL) {
            return globalDedupeCoordinator;
        }
        return new PerTypeDedupeCoordinator("run", strategyFactories("run"));
    }

    private DedupeScope resolveDedupeScope() {
        return DedupeScope.fromString(properties.getDedupeScope());
    }

    private List<Supplier<com.example.autocrawlerdatasetgenerator.normalization.core.dedupe.EntityDedupeStrategy>> strategyFactories(String scope) {
        return List.of(
                () -> new HashDedupeStrategy(scope),
                () -> new SimHashDedupeStrategy(10, scope),
                () -> new MinHashDedupeStrategy(0.85d, 64, 3, scope)
        );
    }

    private List<String> normalizeExtractorList(List<String> extractors) {
        List<String> configured = extractors == null || extractors.isEmpty()
                ? properties.getExtractors()
                : extractors;
        if (configured == null || configured.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String extractor : configured) {
            String normalized = normalize(extractor);
            if (!normalized.isBlank()) {
                unique.add(normalized);
            }
        }
        return new ArrayList<>(unique);
    }

    private NormalizationResult disabledResult(String profile, String dedupeScope, String configFingerprint) {
        return minimalResult(profile, dedupeScope, configFingerprint, "Normalization disabled by config.");
    }

    private NormalizationResult profileMissingResult(String profile, String dedupeScope, String configFingerprint) {
        return minimalResult(profile, dedupeScope, configFingerprint, "Normalization profile not found: " + profile);
    }

    private NormalizationResult minimalResult(String profile, String dedupeScope, String configFingerprint, String note) {
        Instant now = Instant.now();
        NormalizationRunManifest manifest = new NormalizationRunManifest(
                normalize(profile),
                List.of(),
                normalize(properties.getCodeVersion()),
                configFingerprint,
                dedupeScope,
                now.toString(),
                now.toString(),
                0,
                0,
                0
        );
        NormalizationReport report = new NormalizationReport(
                Map.of(),
                Map.of(),
                0d,
                Map.of(
                        "0.0-0.2", 0L,
                        "0.2-0.4", 0L,
                        "0.4-0.6", 0L,
                        "0.6-0.8", 0L,
                        "0.8-1.0", 0L
                ),
                List.of(),
                List.of()
        );
        return new NormalizationResult(
                normalize(profile),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                0,
                0,
                0d,
                Map.of(),
                manifest,
                report,
                List.of(note)
        );
    }

    private String fingerprint(String profile, List<String> extractors, String dedupeScope) {
        NormalizationProperties.Llm llm = properties.getLlm();
        StringBuilder source = new StringBuilder();
        source.append("profile=").append(normalize(profile))
                .append("|extractors=").append(String.join(",", extractors == null ? List.of() : extractors))
                .append("|dedupeScope=").append(normalize(dedupeScope))
                .append("|codeVersion=").append(normalize(properties.getCodeVersion()))
                .append("|llm.enabled=").append(llm.isEnabled())
                .append("|llm.timeoutMs=").append(llm.getTimeoutMs())
                .append("|llm.maxCallsPerMinute=").append(llm.getMaxCallsPerMinute())
                .append("|llm.budgetPerMinute=").append(llm.getBudgetPerMinute());
        return sha256(source.toString());
    }

    private void recordMetrics(NormalizationResult result, long startedNanos) {
        if (metrics == null || result == null) {
            return;
        }
        long elapsedMs = Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
        metrics.incrementCounter("normalization.runs.total");
        metrics.incrementCounter("normalization.entities.total", result.entities().size());
        metrics.incrementCounter("normalization.validations.total", result.validationsTotal());
        metrics.incrementCounter("normalization.merges.total", result.merges().size());
        metrics.incrementCounter("normalization.duration.ms.total", elapsedMs);
        for (Map.Entry<String, Long> entry : result.extractorEntityCounts().entrySet()) {
            String metric = "normalization.extractor." + sanitizeMetricToken(entry.getKey()) + ".entities.total";
            metrics.incrementCounter(metric, Math.max(0L, entry.getValue() == null ? 0L : entry.getValue()));
        }
    }

    private static String sanitizeMetricToken(String value) {
        String normalized = normalize(value).toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) {
            return "unknown";
        }
        return normalized.replaceAll("[^a-z0-9]+", "_");
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static List<String> availableExtractorIds(NormalizationProfile profile) {
        if (profile == null || profile.extractors() == null || profile.extractors().isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        profile.extractors().forEach(extractor -> {
            if (extractor == null) {
                return;
            }
            String normalized = normalize(extractor.id());
            if (!normalized.isBlank()) {
                ids.add(normalized);
            }
        });
        return new ArrayList<>(ids);
    }

    private static Set<String> selectedExtractorIds(List<String> availableExtractorIds, Set<String> enabledExtractors) {
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        if (availableExtractorIds == null || availableExtractorIds.isEmpty()) {
            return selected;
        }
        if (enabledExtractors == null || enabledExtractors.isEmpty()) {
            selected.addAll(availableExtractorIds);
            return selected;
        }
        for (String available : availableExtractorIds) {
            if (enabledExtractors.contains(available)) {
                selected.add(available);
            }
        }
        return selected;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (Exception e) {
            return Integer.toHexString((value == null ? "" : value).hashCode());
        }
    }
}
