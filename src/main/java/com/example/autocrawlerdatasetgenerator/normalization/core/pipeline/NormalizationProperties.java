package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@ConfigurationProperties(prefix = "normalization")
public class NormalizationProperties {
    private boolean enabled = true;
    private boolean persistRuns = true;
    private String profile = "autoparts";
    private List<String> extractors = new ArrayList<>(List.of("dom", "regex", "llm_optional"));
    private String dedupeScope = "run";
    private String codeVersion = "unknown";
    private final Llm llm = new Llm();
    private final ArtifactStore artifactStore = new ArtifactStore();
    private final QualityGate qualityGate = new QualityGate();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getProfile() {
        return profile;
    }

    public boolean isPersistRuns() {
        return persistRuns;
    }

    public void setPersistRuns(boolean persistRuns) {
        this.persistRuns = persistRuns;
    }

    public void setProfile(String profile) {
        this.profile = profile;
    }

    public List<String> getExtractors() {
        return extractors;
    }

    public void setExtractors(List<String> extractors) {
        this.extractors = extractors == null ? new ArrayList<>() : new ArrayList<>(extractors);
    }

    public String getDedupeScope() {
        return dedupeScope;
    }

    public void setDedupeScope(String dedupeScope) {
        this.dedupeScope = dedupeScope;
    }

    public String getCodeVersion() {
        return codeVersion;
    }

    public void setCodeVersion(String codeVersion) {
        this.codeVersion = codeVersion;
    }

    public Llm getLlm() {
        return llm;
    }

    public ArtifactStore getArtifactStore() {
        return artifactStore;
    }

    public QualityGate getQualityGate() {
        return qualityGate;
    }

    public static class Llm {
        private boolean enabled = false;
        private int timeoutMs = 4000;
        private int maxCallsPerMinute = 30;
        private int budgetPerMinute = 50;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(int timeoutMs) {
            this.timeoutMs = timeoutMs;
        }

        public int getMaxCallsPerMinute() {
            return maxCallsPerMinute;
        }

        public void setMaxCallsPerMinute(int maxCallsPerMinute) {
            this.maxCallsPerMinute = maxCallsPerMinute;
        }

        public int getBudgetPerMinute() {
            return budgetPerMinute;
        }

        public void setBudgetPerMinute(int budgetPerMinute) {
            this.budgetPerMinute = budgetPerMinute;
        }
    }

    public static class ArtifactStore {
        private boolean enabled = true;
        private String dir = "normalization-artifacts";
        private boolean compress = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getDir() {
            return dir;
        }

        public void setDir(String dir) {
            this.dir = dir;
        }

        public boolean isCompress() {
            return compress;
        }

        public void setCompress(boolean compress) {
            this.compress = compress;
        }
    }

    public static class QualityGate {
        private boolean enabled = true;
        private int minEntities = 5;
        private double minAverageConfidence = 0.55d;
        private double maxRejectedRate = 0.40d;
        private double maxDuplicateRate = 0.90d;
        private List<String> requiredEntityTypes = new ArrayList<>(List.of("part"));

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getMinEntities() {
            return minEntities;
        }

        public void setMinEntities(int minEntities) {
            this.minEntities = minEntities;
        }

        public double getMinAverageConfidence() {
            return minAverageConfidence;
        }

        public void setMinAverageConfidence(double minAverageConfidence) {
            this.minAverageConfidence = minAverageConfidence;
        }

        public double getMaxRejectedRate() {
            return maxRejectedRate;
        }

        public void setMaxRejectedRate(double maxRejectedRate) {
            this.maxRejectedRate = maxRejectedRate;
        }

        public double getMaxDuplicateRate() {
            return maxDuplicateRate;
        }

        public void setMaxDuplicateRate(double maxDuplicateRate) {
            this.maxDuplicateRate = maxDuplicateRate;
        }

        public List<String> getRequiredEntityTypes() {
            return requiredEntityTypes;
        }

        public void setRequiredEntityTypes(List<String> requiredEntityTypes) {
            this.requiredEntityTypes = requiredEntityTypes == null
                    ? new ArrayList<>()
                    : new ArrayList<>(requiredEntityTypes);
        }
    }
}
