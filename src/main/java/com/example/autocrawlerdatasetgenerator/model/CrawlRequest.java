package com.example.autocrawlerdatasetgenerator.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CrawlRequest {

    @NotEmpty
    private List<@NotBlank String> terms = new ArrayList<>();

    @NotEmpty
    private List<@NotBlank String> seeds = new ArrayList<>();

    private String datasetKey = "";
    private String crawlProfile = "default";
    private String target = "generic";
    private String stateNamespaceMode = "";
    private String termsSource = "";
    private int termsEffectiveCount = 0;

    @Min(1)
    @Max(50000)
    private int maxPages = 500;

    @Min(0)
    @Max(500000)
    private int maxPagesPerHost = 0;

    @Min(0)
    private long maxBytesPerHost = 0L;

    @Min(0)
    @Max(50)
    private int maxDepthPerHost = 0;

    @Min(0)
    @Max(20)
    private int maxDepth = 3;

    private boolean sameHostOnly = true;

    @Min(0)
    @Max(10000)
    private int delayMs = 400;

    @Min(0)
    @Max(600000)
    private int maxBackoffMs = 120000;

    @Min(0)
    @Max(10)
    private int maxRetries = 2;

    @Min(0)
    @Max(600000)
    private int retryFastDelayMs = 800;

    @Min(0)
    @Max(600000)
    private int retrySlowDelayMs = 5000;

    private boolean retryOnForbidden = false;

    @Min(100)
    @Max(60000)
    private int fetchConnectTimeoutMs = 4000;

    @Min(100)
    @Max(120000)
    private int fetchRequestTimeoutMs = 8000;

    @Min(100)
    @Max(120000)
    private int fetchReadTimeoutMs = 8000;

    @Min(0)
    @Max(10000)
    private int progressLogEvery = 50;

    @Min(50)
    @Max(10000)
    private int chunkSize = 900;

    @Min(0)
    @Max(5000)
    private int chunkOverlap = 150;

    @Min(1)
    @Max(10000)
    private int minChunkChars = 300;

    private boolean enforceQualityGate = true;

    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double minQualityScore = 0.35d;

    @NotBlank
    private String outputPath = "dataset.jsonl";
    private boolean outputPathVersioned = true;
    private String datasetName = "";
    private String datasetDescription = "";
    private String datasetOwner = "";
    private String crawlFrequency = "";
    private String datasetVisibility = "private";
    private String datasetLicense = "";
    private String datasetTermsOfUseUrl = "";
    private String datasetSourceAttribution = "";
    private boolean enforcePublishGate = true;
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double publishMinQualityScore = 0.35d;
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double publishMaxFailureRate = 0.40d;
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double publishMaxDuplicateRatio = 0.70d;
    @Min(0)
    private int publishMinChunks = 1;
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double publishMinVolumeRatio = 0.30d;

    private List<@NotBlank String> allowedPathPrefixes = new ArrayList<>();
    private List<@NotBlank String> blockedPathContains = new ArrayList<>();
    private List<@NotBlank String> blockedPathPrefixes = new ArrayList<>();
    private List<@NotBlank String> blockedPathRegexes = new ArrayList<>();
    private Map<@NotBlank String, @Min(1) Integer> pathBucketLimits = new HashMap<>();

    private boolean dropQueryParameters = true;
    private List<@NotBlank String> allowedQueryParameters = new ArrayList<>();
    private List<@NotBlank String> extractors = new ArrayList<>();

    private boolean useSitemaps = true;

    @Min(0)
    @Max(100000)
    private int maxSitemapUrls = 2000;

    private boolean persistState = false;
    @NotBlank
    private String stateDir = ".crawler-state";

    private boolean resumeCrawl = false;
    private boolean frontierSnapshotEnabled = true;
    private String frontierSnapshotPath = "";
    @Min(1)
    @Max(100000)
    private int frontierSnapshotEveryUrls = 100;
    @Min(1)
    @Max(3600)
    private int frontierSnapshotEverySeconds = 30;

    private boolean storeRawPages = true;
    private String rawStorageDir = "";
    private Boolean rawStorageCompress = null;

    @Min(0)
    @Max(86400)
    private int maxRuntimeSeconds = 0;

    @Min(0)
    private long maxMemoryBytes = 0L;

    @Min(0)
    @Max(86400)
    private int maxCpuTimeSeconds = 0;

    private boolean incrementalMode = false;

    @Min(1)
    @Max(500000)
    private int incrementalContentHashSeedLimit = 50000;

    private CrawlMode crawlMode = CrawlMode.DISCOVER;

    @Min(1)
    @Max(100000)
    private int maxProductCandidates = 3000;

    @Min(1)
    @Max(10000)
    private int maxProductDetails = 1000;

    public List<String> getTerms() {
        return terms;
    }

    public void setTerms(List<String> terms) {
        this.terms = terms;
    }

    public List<String> getSeeds() {
        return seeds;
    }

    public void setSeeds(List<String> seeds) {
        this.seeds = seeds;
    }

    public String getDatasetKey() {
        return datasetKey;
    }

    public void setDatasetKey(String datasetKey) {
        this.datasetKey = datasetKey;
    }

    public String getCrawlProfile() {
        return crawlProfile;
    }

    public void setCrawlProfile(String crawlProfile) {
        this.crawlProfile = crawlProfile;
    }

    public String getTarget() {
        return target;
    }

    public void setTarget(String target) {
        this.target = target;
    }

    public String getStateNamespaceMode() {
        return stateNamespaceMode;
    }

    public void setStateNamespaceMode(String stateNamespaceMode) {
        this.stateNamespaceMode = stateNamespaceMode;
    }

    public String getTermsSource() {
        return termsSource;
    }

    public void setTermsSource(String termsSource) {
        this.termsSource = termsSource;
    }

    public int getTermsEffectiveCount() {
        return termsEffectiveCount;
    }

    public void setTermsEffectiveCount(int termsEffectiveCount) {
        this.termsEffectiveCount = termsEffectiveCount;
    }

    public int getMaxPages() {
        return maxPages;
    }

    public void setMaxPages(int maxPages) {
        this.maxPages = maxPages;
    }

    public int getMaxDepth() {
        return maxDepth;
    }

    public void setMaxDepth(int maxDepth) {
        this.maxDepth = maxDepth;
    }

    public int getMaxPagesPerHost() {
        return maxPagesPerHost;
    }

    public void setMaxPagesPerHost(int maxPagesPerHost) {
        this.maxPagesPerHost = maxPagesPerHost;
    }

    public long getMaxBytesPerHost() {
        return maxBytesPerHost;
    }

    public void setMaxBytesPerHost(long maxBytesPerHost) {
        this.maxBytesPerHost = maxBytesPerHost;
    }

    public int getMaxDepthPerHost() {
        return maxDepthPerHost;
    }

    public void setMaxDepthPerHost(int maxDepthPerHost) {
        this.maxDepthPerHost = maxDepthPerHost;
    }

    public boolean isSameHostOnly() {
        return sameHostOnly;
    }

    public void setSameHostOnly(boolean sameHostOnly) {
        this.sameHostOnly = sameHostOnly;
    }

    public int getDelayMs() {
        return delayMs;
    }

    public void setDelayMs(int delayMs) {
        this.delayMs = delayMs;
    }

    public int getMaxBackoffMs() {
        return maxBackoffMs;
    }

    public void setMaxBackoffMs(int maxBackoffMs) {
        this.maxBackoffMs = maxBackoffMs;
    }

    public int getProgressLogEvery() {
        return progressLogEvery;
    }

    public void setProgressLogEvery(int progressLogEvery) {
        this.progressLogEvery = progressLogEvery;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public int getRetryFastDelayMs() {
        return retryFastDelayMs;
    }

    public void setRetryFastDelayMs(int retryFastDelayMs) {
        this.retryFastDelayMs = retryFastDelayMs;
    }

    public int getRetrySlowDelayMs() {
        return retrySlowDelayMs;
    }

    public void setRetrySlowDelayMs(int retrySlowDelayMs) {
        this.retrySlowDelayMs = retrySlowDelayMs;
    }

    public boolean isRetryOnForbidden() {
        return retryOnForbidden;
    }

    public void setRetryOnForbidden(boolean retryOnForbidden) {
        this.retryOnForbidden = retryOnForbidden;
    }

    public int getFetchConnectTimeoutMs() {
        return fetchConnectTimeoutMs;
    }

    public void setFetchConnectTimeoutMs(int fetchConnectTimeoutMs) {
        this.fetchConnectTimeoutMs = fetchConnectTimeoutMs;
    }

    public int getFetchRequestTimeoutMs() {
        return fetchRequestTimeoutMs;
    }

    public void setFetchRequestTimeoutMs(int fetchRequestTimeoutMs) {
        this.fetchRequestTimeoutMs = fetchRequestTimeoutMs;
    }

    public int getFetchReadTimeoutMs() {
        return fetchReadTimeoutMs;
    }

    public void setFetchReadTimeoutMs(int fetchReadTimeoutMs) {
        this.fetchReadTimeoutMs = fetchReadTimeoutMs;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public void setChunkSize(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    public int getChunkOverlap() {
        return chunkOverlap;
    }

    public void setChunkOverlap(int chunkOverlap) {
        this.chunkOverlap = chunkOverlap;
    }

    public int getMinChunkChars() {
        return minChunkChars;
    }

    public void setMinChunkChars(int minChunkChars) {
        this.minChunkChars = minChunkChars;
    }

    public boolean isEnforceQualityGate() {
        return enforceQualityGate;
    }

    public void setEnforceQualityGate(boolean enforceQualityGate) {
        this.enforceQualityGate = enforceQualityGate;
    }

    public double getMinQualityScore() {
        return minQualityScore;
    }

    public void setMinQualityScore(double minQualityScore) {
        this.minQualityScore = minQualityScore;
    }

    public String getOutputPath() {
        return outputPath;
    }

    public void setOutputPath(String outputPath) {
        this.outputPath = outputPath;
    }

    public boolean isOutputPathVersioned() {
        return outputPathVersioned;
    }

    public void setOutputPathVersioned(boolean outputPathVersioned) {
        this.outputPathVersioned = outputPathVersioned;
    }

    public String getDatasetName() {
        return datasetName;
    }

    public void setDatasetName(String datasetName) {
        this.datasetName = datasetName;
    }

    public String getDatasetDescription() {
        return datasetDescription;
    }

    public void setDatasetDescription(String datasetDescription) {
        this.datasetDescription = datasetDescription;
    }

    public String getDatasetOwner() {
        return datasetOwner;
    }

    public void setDatasetOwner(String datasetOwner) {
        this.datasetOwner = datasetOwner;
    }

    public String getCrawlFrequency() {
        return crawlFrequency;
    }

    public void setCrawlFrequency(String crawlFrequency) {
        this.crawlFrequency = crawlFrequency;
    }

    public String getDatasetVisibility() {
        return datasetVisibility;
    }

    public void setDatasetVisibility(String datasetVisibility) {
        this.datasetVisibility = datasetVisibility;
    }

    public String getDatasetLicense() {
        return datasetLicense;
    }

    public void setDatasetLicense(String datasetLicense) {
        this.datasetLicense = datasetLicense;
    }

    public String getDatasetTermsOfUseUrl() {
        return datasetTermsOfUseUrl;
    }

    public void setDatasetTermsOfUseUrl(String datasetTermsOfUseUrl) {
        this.datasetTermsOfUseUrl = datasetTermsOfUseUrl;
    }

    public String getDatasetSourceAttribution() {
        return datasetSourceAttribution;
    }

    public void setDatasetSourceAttribution(String datasetSourceAttribution) {
        this.datasetSourceAttribution = datasetSourceAttribution;
    }

    public boolean isEnforcePublishGate() {
        return enforcePublishGate;
    }

    public void setEnforcePublishGate(boolean enforcePublishGate) {
        this.enforcePublishGate = enforcePublishGate;
    }

    public double getPublishMinQualityScore() {
        return publishMinQualityScore;
    }

    public void setPublishMinQualityScore(double publishMinQualityScore) {
        this.publishMinQualityScore = publishMinQualityScore;
    }

    public double getPublishMaxFailureRate() {
        return publishMaxFailureRate;
    }

    public void setPublishMaxFailureRate(double publishMaxFailureRate) {
        this.publishMaxFailureRate = publishMaxFailureRate;
    }

    public double getPublishMaxDuplicateRatio() {
        return publishMaxDuplicateRatio;
    }

    public void setPublishMaxDuplicateRatio(double publishMaxDuplicateRatio) {
        this.publishMaxDuplicateRatio = publishMaxDuplicateRatio;
    }

    public int getPublishMinChunks() {
        return publishMinChunks;
    }

    public void setPublishMinChunks(int publishMinChunks) {
        this.publishMinChunks = publishMinChunks;
    }

    public double getPublishMinVolumeRatio() {
        return publishMinVolumeRatio;
    }

    public void setPublishMinVolumeRatio(double publishMinVolumeRatio) {
        this.publishMinVolumeRatio = publishMinVolumeRatio;
    }

    public List<String> getAllowedPathPrefixes() {
        return allowedPathPrefixes;
    }

    public void setAllowedPathPrefixes(List<String> allowedPathPrefixes) {
        this.allowedPathPrefixes = allowedPathPrefixes;
    }

    public List<String> getBlockedPathContains() {
        return blockedPathContains;
    }

    public void setBlockedPathContains(List<String> blockedPathContains) {
        this.blockedPathContains = blockedPathContains;
    }

    public List<String> getBlockedPathPrefixes() {
        return blockedPathPrefixes;
    }

    public void setBlockedPathPrefixes(List<String> blockedPathPrefixes) {
        this.blockedPathPrefixes = blockedPathPrefixes;
    }

    public List<String> getBlockedPathRegexes() {
        return blockedPathRegexes;
    }

    public void setBlockedPathRegexes(List<String> blockedPathRegexes) {
        this.blockedPathRegexes = blockedPathRegexes;
    }

    public Map<String, Integer> getPathBucketLimits() {
        return pathBucketLimits;
    }

    public void setPathBucketLimits(Map<String, Integer> pathBucketLimits) {
        this.pathBucketLimits = pathBucketLimits;
    }

    public boolean isDropQueryParameters() {
        return dropQueryParameters;
    }

    public void setDropQueryParameters(boolean dropQueryParameters) {
        this.dropQueryParameters = dropQueryParameters;
    }

    public List<String> getAllowedQueryParameters() {
        return allowedQueryParameters;
    }

    public void setAllowedQueryParameters(List<String> allowedQueryParameters) {
        this.allowedQueryParameters = allowedQueryParameters;
    }

    public List<String> getExtractors() {
        return extractors;
    }

    public void setExtractors(List<String> extractors) {
        this.extractors = extractors;
    }

    public boolean isUseSitemaps() {
        return useSitemaps;
    }

    public void setUseSitemaps(boolean useSitemaps) {
        this.useSitemaps = useSitemaps;
    }

    public int getMaxSitemapUrls() {
        return maxSitemapUrls;
    }

    public void setMaxSitemapUrls(int maxSitemapUrls) {
        this.maxSitemapUrls = maxSitemapUrls;
    }

    public boolean isPersistState() {
        return persistState;
    }

    public void setPersistState(boolean persistState) {
        this.persistState = persistState;
    }

    public String getStateDir() {
        return stateDir;
    }

    public void setStateDir(String stateDir) {
        this.stateDir = stateDir;
    }

    public boolean isResumeCrawl() {
        return resumeCrawl;
    }

    public void setResumeCrawl(boolean resumeCrawl) {
        this.resumeCrawl = resumeCrawl;
    }

    public boolean isFrontierSnapshotEnabled() {
        return frontierSnapshotEnabled;
    }

    public void setFrontierSnapshotEnabled(boolean frontierSnapshotEnabled) {
        this.frontierSnapshotEnabled = frontierSnapshotEnabled;
    }

    public String getFrontierSnapshotPath() {
        return frontierSnapshotPath;
    }

    public void setFrontierSnapshotPath(String frontierSnapshotPath) {
        this.frontierSnapshotPath = frontierSnapshotPath;
    }

    public int getFrontierSnapshotEveryUrls() {
        return frontierSnapshotEveryUrls;
    }

    public void setFrontierSnapshotEveryUrls(int frontierSnapshotEveryUrls) {
        this.frontierSnapshotEveryUrls = frontierSnapshotEveryUrls;
    }

    public int getFrontierSnapshotEverySeconds() {
        return frontierSnapshotEverySeconds;
    }

    public void setFrontierSnapshotEverySeconds(int frontierSnapshotEverySeconds) {
        this.frontierSnapshotEverySeconds = frontierSnapshotEverySeconds;
    }

    public boolean isStoreRawPages() {
        return storeRawPages;
    }

    public void setStoreRawPages(boolean storeRawPages) {
        this.storeRawPages = storeRawPages;
    }

    public String getRawStorageDir() {
        return rawStorageDir;
    }

    public void setRawStorageDir(String rawStorageDir) {
        this.rawStorageDir = rawStorageDir;
    }

    public Boolean getRawStorageCompress() {
        return rawStorageCompress;
    }

    public void setRawStorageCompress(Boolean rawStorageCompress) {
        this.rawStorageCompress = rawStorageCompress;
    }

    public int getMaxRuntimeSeconds() {
        return maxRuntimeSeconds;
    }

    public void setMaxRuntimeSeconds(int maxRuntimeSeconds) {
        this.maxRuntimeSeconds = maxRuntimeSeconds;
    }

    public long getMaxMemoryBytes() {
        return maxMemoryBytes;
    }

    public void setMaxMemoryBytes(long maxMemoryBytes) {
        this.maxMemoryBytes = maxMemoryBytes;
    }

    public int getMaxCpuTimeSeconds() {
        return maxCpuTimeSeconds;
    }

    public void setMaxCpuTimeSeconds(int maxCpuTimeSeconds) {
        this.maxCpuTimeSeconds = maxCpuTimeSeconds;
    }

    public boolean isIncrementalMode() {
        return incrementalMode;
    }

    public void setIncrementalMode(boolean incrementalMode) {
        this.incrementalMode = incrementalMode;
    }

    public int getIncrementalContentHashSeedLimit() {
        return incrementalContentHashSeedLimit;
    }

    public void setIncrementalContentHashSeedLimit(int incrementalContentHashSeedLimit) {
        this.incrementalContentHashSeedLimit = incrementalContentHashSeedLimit;
    }

    public CrawlMode getCrawlMode() {
        return crawlMode;
    }

    public void setCrawlMode(CrawlMode crawlMode) {
        this.crawlMode = crawlMode == null ? CrawlMode.DISCOVER : crawlMode;
    }

    public int getMaxProductCandidates() {
        return maxProductCandidates;
    }

    public void setMaxProductCandidates(int maxProductCandidates) {
        this.maxProductCandidates = maxProductCandidates;
    }

    public int getMaxProductDetails() {
        return maxProductDetails;
    }

    public void setMaxProductDetails(int maxProductDetails) {
        this.maxProductDetails = maxProductDetails;
    }
}
