package com.example.autocrawlerdatasetgenerator.model;

public class AdminCrawlForm {
    private String terms = "autopecas";
    private String seeds = "";
    private String datasetName = "";
    private String datasetOwner = "admin";
    private String outputPath = "datasets/{dataset}-{version}.jsonl";
    private int maxPages = 500;
    private int maxDepth = 3;
    private int delayMs = 600;
    private int maxRetries = 2;
    private boolean sameHostOnly = true;
    private boolean useSitemaps = true;
    private boolean enforceQualityGate = true;
    private String extractors = "plain-text, html-main";
    private String allowedPathPrefixes = "";
    private String blockedPathPrefixes = "/login\n/search";
    private String crawlMode = "DISCOVER";
    private int maxProductCandidates = 3000;
    private int maxProductDetails = 1000;
    private boolean includeTermBank = true;
    private String crawlProfile = "default";
    private String target = "generic";
    private String datasetKey = "";
    private String stateNamespaceMode = "DATASET";
    private String stateDir = "";
    private boolean persistState = true;
    private boolean resumeCrawl = true;

    public String getTerms() {
        return terms;
    }

    public void setTerms(String terms) {
        this.terms = terms;
    }

    public String getSeeds() {
        return seeds;
    }

    public void setSeeds(String seeds) {
        this.seeds = seeds;
    }

    public String getDatasetName() {
        return datasetName;
    }

    public void setDatasetName(String datasetName) {
        this.datasetName = datasetName;
    }

    public String getDatasetOwner() {
        return datasetOwner;
    }

    public void setDatasetOwner(String datasetOwner) {
        this.datasetOwner = datasetOwner;
    }

    public String getOutputPath() {
        return outputPath;
    }

    public void setOutputPath(String outputPath) {
        this.outputPath = outputPath;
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

    public int getDelayMs() {
        return delayMs;
    }

    public void setDelayMs(int delayMs) {
        this.delayMs = delayMs;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public boolean isSameHostOnly() {
        return sameHostOnly;
    }

    public void setSameHostOnly(boolean sameHostOnly) {
        this.sameHostOnly = sameHostOnly;
    }

    public boolean isUseSitemaps() {
        return useSitemaps;
    }

    public void setUseSitemaps(boolean useSitemaps) {
        this.useSitemaps = useSitemaps;
    }

    public boolean isEnforceQualityGate() {
        return enforceQualityGate;
    }

    public void setEnforceQualityGate(boolean enforceQualityGate) {
        this.enforceQualityGate = enforceQualityGate;
    }

    public String getExtractors() {
        return extractors;
    }

    public void setExtractors(String extractors) {
        this.extractors = extractors;
    }

    public String getAllowedPathPrefixes() {
        return allowedPathPrefixes;
    }

    public void setAllowedPathPrefixes(String allowedPathPrefixes) {
        this.allowedPathPrefixes = allowedPathPrefixes;
    }

    public String getBlockedPathPrefixes() {
        return blockedPathPrefixes;
    }

    public void setBlockedPathPrefixes(String blockedPathPrefixes) {
        this.blockedPathPrefixes = blockedPathPrefixes;
    }

    public String getCrawlMode() {
        return crawlMode;
    }

    public void setCrawlMode(String crawlMode) {
        this.crawlMode = crawlMode;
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

    public boolean isIncludeTermBank() {
        return includeTermBank;
    }

    public void setIncludeTermBank(boolean includeTermBank) {
        this.includeTermBank = includeTermBank;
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

    public String getDatasetKey() {
        return datasetKey;
    }

    public void setDatasetKey(String datasetKey) {
        this.datasetKey = datasetKey;
    }

    public String getStateNamespaceMode() {
        return stateNamespaceMode;
    }

    public void setStateNamespaceMode(String stateNamespaceMode) {
        this.stateNamespaceMode = stateNamespaceMode;
    }

    public String getStateDir() {
        return stateDir;
    }

    public void setStateDir(String stateDir) {
        this.stateDir = stateDir;
    }

    public boolean isPersistState() {
        return persistState;
    }

    public void setPersistState(boolean persistState) {
        this.persistState = persistState;
    }

    public boolean isResumeCrawl() {
        return resumeCrawl;
    }

    public void setResumeCrawl(boolean resumeCrawl) {
        this.resumeCrawl = resumeCrawl;
    }
}
