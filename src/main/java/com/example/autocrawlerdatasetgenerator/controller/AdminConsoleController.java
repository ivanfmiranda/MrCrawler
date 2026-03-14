package com.example.autocrawlerdatasetgenerator.controller;

import com.example.autocrawlerdatasetgenerator.model.AdminCrawlForm;
import com.example.autocrawlerdatasetgenerator.model.AdminCrawlConfigPreset;
import com.example.autocrawlerdatasetgenerator.model.AdminDatasetCatalogRow;
import com.example.autocrawlerdatasetgenerator.model.AdminDatasetRegistryGroup;
import com.example.autocrawlerdatasetgenerator.model.AdminInstanceInfo;
import com.example.autocrawlerdatasetgenerator.model.AdminOpsSummary;
import com.example.autocrawlerdatasetgenerator.model.AdminRunViewRow;
import com.example.autocrawlerdatasetgenerator.model.CrawlRequest;
import com.example.autocrawlerdatasetgenerator.model.CrawlMode;
import com.example.autocrawlerdatasetgenerator.model.CrawlRunSummary;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportFormat;
import com.example.autocrawlerdatasetgenerator.model.DatasetExportJobResult;
import com.example.autocrawlerdatasetgenerator.model.DatasetSummary;
import com.example.autocrawlerdatasetgenerator.model.LiveRunProgress;
import com.example.autocrawlerdatasetgenerator.model.RunChunkSample;
import com.example.autocrawlerdatasetgenerator.model.RunFailureSample;
import com.example.autocrawlerdatasetgenerator.model.RunControlActionResult;
import com.example.autocrawlerdatasetgenerator.model.RunControlStatusResult;
import com.example.autocrawlerdatasetgenerator.core.ScopePolicy;
import com.example.autocrawlerdatasetgenerator.core.UrlCanonicalizer;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationInput;
import com.example.autocrawlerdatasetgenerator.normalization.core.pipeline.NormalizationRunExecution;
import com.example.autocrawlerdatasetgenerator.model.RunProductCandidateSample;
import com.example.autocrawlerdatasetgenerator.model.RunProductExtractedSample;
import com.example.autocrawlerdatasetgenerator.service.AdminCrawlRunnerService;
import com.example.autocrawlerdatasetgenerator.service.AdminCrawlConfigService;
import com.example.autocrawlerdatasetgenerator.service.AdminArtifactViewService;
import com.example.autocrawlerdatasetgenerator.service.AdminInstanceInfoService;
import com.example.autocrawlerdatasetgenerator.service.AdminOpsService;
import com.example.autocrawlerdatasetgenerator.service.AdminRunTelemetryService;
import com.example.autocrawlerdatasetgenerator.service.AdminTermBankService;
import com.example.autocrawlerdatasetgenerator.service.CrawlMetadataService;
import com.example.autocrawlerdatasetgenerator.service.DatasetExportService;
import com.example.autocrawlerdatasetgenerator.service.NormalizationRunService;
import com.example.autocrawlerdatasetgenerator.service.RunControlService;
import com.example.autocrawlerdatasetgenerator.service.SourceRegistryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.time.Instant;

@Controller
@RequestMapping("/admin")
public class AdminConsoleController {
    private static final Logger log = LoggerFactory.getLogger(AdminConsoleController.class);
    private final AdminOpsService adminOpsService;
    private final CrawlMetadataService metadataService;
    private final AdminRunTelemetryService telemetryService;
    private final AdminCrawlRunnerService crawlRunnerService;
    private final AdminCrawlConfigService crawlConfigService;
    private final AdminArtifactViewService artifactViewService;
    private final AdminInstanceInfoService instanceInfoService;
    private final RunControlService runControlService;
    private final DatasetExportService exportService;
    private final NormalizationRunService normalizationRunService;
    private final AdminTermBankService termBankService;
    private final SourceRegistryService sourceRegistryService;
    private final ObjectMapper mapper = new ObjectMapper();

    public AdminConsoleController(
            AdminOpsService adminOpsService,
            CrawlMetadataService metadataService,
            AdminRunTelemetryService telemetryService,
            AdminCrawlRunnerService crawlRunnerService,
            AdminCrawlConfigService crawlConfigService,
            AdminArtifactViewService artifactViewService,
            AdminInstanceInfoService instanceInfoService,
            RunControlService runControlService,
            DatasetExportService exportService,
            NormalizationRunService normalizationRunService,
            AdminTermBankService termBankService,
            SourceRegistryService sourceRegistryService
    ) {
        this.adminOpsService = adminOpsService;
        this.metadataService = metadataService;
        this.telemetryService = telemetryService;
        this.crawlRunnerService = crawlRunnerService;
        this.crawlConfigService = crawlConfigService;
        this.artifactViewService = artifactViewService;
        this.instanceInfoService = instanceInfoService;
        this.runControlService = runControlService;
        this.exportService = exportService;
        this.normalizationRunService = normalizationRunService;
        this.termBankService = termBankService;
        this.sourceRegistryService = sourceRegistryService;
    }

    @ModelAttribute("instanceInfo")
    public AdminInstanceInfo instanceInfo() {
        return instanceInfoService.currentInfo();
    }

    @GetMapping
    public String dashboard(Model model) {
        AdminOpsSummary summary = adminOpsService.summary();
        List<LiveRunProgress> liveRuns = telemetryService.latest(200);
        LiveRunProgress currentRun = liveRuns.stream()
                .filter(v -> "RUNNING".equalsIgnoreCase(v.status()))
                .findFirst()
                .orElse(null);
        model.addAttribute("summary", summary);
        model.addAttribute("currentRun", currentRun);
        model.addAttribute("recentRuns", adminOpsService.listRuns(null, null, 20));
        return "admin/dashboard";
    }

    @GetMapping("/runs")
    public String runs(
            @RequestParam(required = false) String dataset,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "200") int limit,
            Model model
    ) {
        int safeLimit = Math.max(1, Math.min(1000, limit));
        List<AdminRunViewRow> mergedRows = loadAdminRunRows(dataset, status, safeLimit);
        model.addAttribute("runs", mergedRows);
        model.addAttribute("dataset", dataset == null ? "" : dataset);
        model.addAttribute("status", status == null ? "" : status);
        model.addAttribute("limit", safeLimit);
        return "admin/runs";
    }

    @GetMapping("/runs/data")
    @ResponseBody
    public List<AdminRunViewRow> runsData(
            @RequestParam(required = false) String dataset,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "200") int limit
    ) {
        int safeLimit = Math.max(1, Math.min(1000, limit));
        return loadAdminRunRows(dataset, status, safeLimit);
    }

    @GetMapping("/runs/{runId}")
    public String runDetail(
            @PathVariable String runId,
            @RequestParam(required = false) String started,
            @RequestParam(required = false) String stop,
            @RequestParam(required = false) String export,
            Model model
    ) {
        Optional<CrawlRunSummary> runOpt = metadataService.runById(runId);
        Optional<LiveRunProgress> liveOpt = telemetryService.progress(runId);

        CrawlRunSummary run = runOpt.orElseGet(() -> liveFallback(runId, liveOpt.orElse(null)));
        RunControlStatusResult control = runControlService.status(runId);
        String requestJson = prettyRequestJson(runId);

        model.addAttribute("runId", runId);
        model.addAttribute("run", run);
        model.addAttribute("live", liveOpt.orElse(null));
        model.addAttribute("stats", metadataService.runStats(runId));
        model.addAttribute("control", control);
        model.addAttribute("requestJson", requestJson);
        model.addAttribute("started", started);
        model.addAttribute("stop", stop);
        model.addAttribute("export", export);
        return "admin/run-detail";
    }

    @GetMapping("/runs/{runId}/progress")
    public String runProgress(@PathVariable String runId, Model model) {
        Optional<CrawlRunSummary> runOpt = metadataService.runById(runId);
        Optional<LiveRunProgress> liveOpt = telemetryService.progress(runId);
        CrawlRunSummary run = runOpt.orElseGet(() -> liveFallback(runId, liveOpt.orElse(null)));
        model.addAttribute("run", run);
        model.addAttribute("live", liveOpt.orElse(null));
        model.addAttribute("stats", metadataService.runStats(runId));
        return "admin/fragments/progress :: content";
    }

    @GetMapping("/runs/{runId}/chunks")
    public String runChunks(
            @PathVariable String runId,
            @RequestParam(defaultValue = "25") int limit,
            Model model
    ) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        List<RunChunkSample> chunks = metadataService.listRunChunks(runId, safeLimit);
        model.addAttribute("chunks", chunks);
        return "admin/fragments/chunks :: content";
    }

    @GetMapping("/runs/{runId}/failures")
    public String runFailures(
            @PathVariable String runId,
            @RequestParam(defaultValue = "25") int limit,
            Model model
    ) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        List<RunFailureSample> failures = metadataService.listRunFailures(runId, safeLimit);
        model.addAttribute("failures", failures);
        return "admin/fragments/failures :: content";
    }

    @GetMapping("/runs/{runId}/products/candidates")
    public String runProductCandidates(
            @PathVariable String runId,
            @RequestParam(defaultValue = "50") int limit,
            Model model
    ) {
        int safeLimit = Math.max(1, Math.min(500, limit));
        List<RunProductCandidateSample> candidates = artifactViewService.listRunProductCandidates(runId, safeLimit);
        model.addAttribute("candidates", candidates);
        return "admin/fragments/product-candidates :: content";
    }

    @GetMapping("/runs/{runId}/products/extracted")
    public String runProductExtracted(
            @PathVariable String runId,
            @RequestParam(defaultValue = "50") int limit,
            Model model
    ) {
        int safeLimit = Math.max(1, Math.min(500, limit));
        List<RunProductExtractedSample> products = artifactViewService.listRunProductExtracted(runId, safeLimit);
        model.addAttribute("products", products);
        return "admin/fragments/product-extracted :: content";
    }

    @GetMapping("/runs/{runId}/normalization")
    public String runNormalization(
            @PathVariable String runId,
            @RequestParam(defaultValue = "10") int sample,
            @RequestParam(defaultValue = "false") boolean persist,
            Model model
    ) {
        int safeSample = Math.max(1, Math.min(200, sample));
        NormalizationPreviewData previewData = normalizeRunChunks(runId, safeSample, persist);
        model.addAttribute("normalization", previewData.execution().result());
        model.addAttribute("normalizationExecution", previewData.execution());
        model.addAttribute("runId", runId);
        model.addAttribute("chunkSampleCount", previewData.chunkCount());
        model.addAttribute("requestedSample", safeSample);
        return "admin/fragments/normalization :: content";
    }

    @GetMapping(value = "/runs/{runId}/normalization/download", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<String> downloadNormalization(
            @PathVariable String runId,
            @RequestParam(defaultValue = "200") int sample
    ) throws Exception {
        int safeSample = Math.max(1, Math.min(1000, sample));
        NormalizationPreviewData previewData = normalizeRunChunks(runId, safeSample, false);
        String body = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(previewData.execution());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"normalization-" + runId + ".json\"")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    @GetMapping("/crawl")
    public String crawlForm(
            @RequestParam(value = "configId", required = false) String configId,
            Model model
    ) {
        String selectedConfigId = safe(configId);
        Optional<AdminCrawlConfigPreset> selectedPreset = crawlConfigService.loadConfig(selectedConfigId);
        if (!model.containsAttribute("form")) {
            AdminCrawlForm form = selectedPreset
                    .map(AdminCrawlConfigPreset::form)
                    .orElseGet(AdminCrawlForm::new);
            model.addAttribute("form", form);
        }
        AdminCrawlForm currentForm = (AdminCrawlForm) model.getAttribute("form");
        addCrawlReadinessModel(currentForm, model);
        model.addAttribute("crawlConfigs", crawlConfigService.listConfigs());
        model.addAttribute("termBankTerms", termBankService.listTerms(500));
        model.addAttribute("selectedConfigId", selectedConfigId);
        if (!model.containsAttribute("configName")) {
            model.addAttribute("configName", selectedPreset.map(AdminCrawlConfigPreset::configName).orElse(""));
        }
        return "admin/crawl-form";
    }

    @PostMapping("/crawl/configs/save")
    public String saveCrawlConfig(
            @ModelAttribute("form") AdminCrawlForm form,
            @RequestParam(value = "configName", required = false) String configName,
            RedirectAttributes redirectAttributes
    ) {
        AdminCrawlConfigService.SaveResult result = crawlConfigService.saveConfig(configName, form);
        if (!result.saved()) {
            redirectAttributes.addFlashAttribute("error", safeDefault(result.message(), "Falha ao salvar configuracao."));
            redirectAttributes.addFlashAttribute("form", form);
            redirectAttributes.addFlashAttribute("configName", safe(configName));
            return "redirect:/admin/crawl";
        }
        redirectAttributes.addFlashAttribute("messageType", "success");
        redirectAttributes.addFlashAttribute("message", "Configuracao salva: " + safeDefault(result.configName(), "preset"));
        return "redirect:/admin/crawl?configId=" + safe(result.configId());
    }

    @PostMapping("/crawl")
    public String startCrawl(@ModelAttribute("form") AdminCrawlForm form, RedirectAttributes redirectAttributes) {
        List<String> formTerms = parseList(form.getTerms());
        List<String> termBankTerms = form.isIncludeTermBank() ? termBankService.listTerms(500) : List.of();
        TermsResolution terms = resolveTerms(formTerms, termBankTerms);
        List<String> seeds = parseList(form.getSeeds());
        log.info(
                "[crawl-request] dataset={} owner={} mode={} terms={} termsSource={} seeds={} maxPages={} seedSample={}",
                safe(form.getDatasetName()),
                safe(form.getDatasetOwner()),
                safe(form.getCrawlMode()).isBlank() ? "DISCOVER" : safe(form.getCrawlMode()).toUpperCase(Locale.ROOT),
                terms.effectiveTerms().size(),
                terms.source(),
                seeds.size(),
                Math.max(1, form.getMaxPages()),
                String.join(", ", seeds.stream().limit(3).toList())
        );

        if (terms.effectiveTerms().isEmpty()) {
            log.warn("[crawl-request-rejected] reason=NO_TERMS dataset={}", safe(form.getDatasetName()));
            redirectAttributes.addFlashAttribute("error", "Informe pelo menos um termo de busca.");
            redirectAttributes.addFlashAttribute("form", form);
            return "redirect:/admin/crawl";
        }

        if (seeds.isEmpty()) {
            log.warn("[crawl-request-rejected] reason=NO_SEEDS dataset={}", safe(form.getDatasetName()));
            redirectAttributes.addFlashAttribute("error", "Informe pelo menos uma seed URL valida para iniciar a run.");
            redirectAttributes.addFlashAttribute("form", form);
            return "redirect:/admin/crawl";
        }
        SeedValidation seedValidation = validateSeeds(seeds);
        if (seedValidation.validSeeds().isEmpty()) {
            log.warn("[crawl-request-rejected] reason=INVALID_SEEDS dataset={} invalidCount={}", safe(form.getDatasetName()), seedValidation.invalidSeeds().size());
            String invalidPreview = seedValidation.invalidSeeds().isEmpty()
                    ? ""
                    : " Seeds invalidas (amostra): " + String.join(", ", seedValidation.invalidSeeds().stream().limit(3).toList()) + ".";
            redirectAttributes.addFlashAttribute(
                    "error",
                    "Nenhuma seed URL valida encontrada. Use URLs http/https (ex.: https://www.exemplo.com)." + invalidPreview
            );
            redirectAttributes.addFlashAttribute("form", form);
            return "redirect:/admin/crawl";
        }
        if (!seedValidation.invalidSeeds().isEmpty()) {
            redirectAttributes.addFlashAttribute(
                    "messageType",
                    "warning"
            );
            redirectAttributes.addFlashAttribute(
                    "message",
                    "Algumas seeds foram ignoradas por serem invalidas: "
                            + String.join(", ", seedValidation.invalidSeeds().stream().limit(5).toList())
            );
        }

        CrawlRequest request = toRequest(form, terms, seedValidation.validSeeds());
        RequestOptimization optimization = optimizeRequest(request);
        request = optimization.request();
        List<String> blockedHosts = blockedSeedHosts(request.getSeeds());
        if (!blockedHosts.isEmpty()) {
            log.warn("[crawl-request-rejected] reason=BLOCKED_HOST dataset={} blockedHosts={}", safe(request.getDatasetName()), blockedHosts);
            redirectAttributes.addFlashAttribute(
                    "error",
                    "Run inviavel neste ambiente. Hosts bloqueados pelo source registry: "
                            + String.join(", ", blockedHosts)
                            + ". Faça onboarding em /compliance/sources antes de iniciar."
            );
            redirectAttributes.addFlashAttribute("form", form);
            return "redirect:/admin/crawl";
        }
        if (!optimization.removedSeeds().isEmpty()) {
            log.info(
                    "[crawl-request-normalized] dataset={} removedSeeds={} sample={}",
                    safe(request.getDatasetName()),
                    optimization.removedSeeds().size(),
                    String.join(", ", optimization.removedSeeds().stream().limit(3).toList())
            );
        }
        if (!optimization.adjustments().isEmpty()) {
            log.info(
                    "[crawl-request-adjusted] dataset={} adjustments={}",
                    safe(request.getDatasetName()),
                    String.join(" | ", optimization.adjustments())
            );
        }
        AdminCrawlRunnerService.StartResult started = crawlRunnerService.startAsync(request);
        log.info(
                "[crawl-scheduled] launchId={} runId={} dispatchId={} dataset={} mode={} seeds={} terms={}",
                safe(started.launchId()),
                safe(started.runId()),
                safe(started.launchId()),
                safe(request.getDatasetName()),
                request.getCrawlMode() == null ? "DISCOVER" : request.getCrawlMode().name(),
                request.getSeeds() == null ? 0 : request.getSeeds().size(),
                request.getTerms() == null ? 0 : request.getTerms().size()
        );
        if (started.runId() != null && !started.runId().isBlank()) {
            return "redirect:/admin/runs/" + started.runId() + "?started=ok";
        }
        String message = safe(started.message());
        if (message.isBlank()) {
            message = "Solicitacao enviada, mas o runId ainda nao ficou disponivel.";
        }
        redirectAttributes.addFlashAttribute("messageType", "warning");
        redirectAttributes.addFlashAttribute("message", message);
        return "redirect:/admin/runs";
    }

    @PostMapping("/runs/{runId}/stop")
    public String stopRun(@PathVariable String runId) {
        RunControlActionResult result = runControlService.requestCancel(runId);
        return "redirect:/admin/runs/" + runId + "?stop=" + (result.accepted() ? "ok" : "fail");
    }

    @PostMapping("/runs/{runId}/export")
    public String exportRun(
            @PathVariable String runId,
            @RequestParam(defaultValue = "jsonl") String format
    ) {
        if (!metadataService.isEnabled()) {
            return "redirect:/admin/runs/" + runId + "?export=metadata-disabled";
        }
        Optional<CrawlRunSummary> runOpt = metadataService.runById(runId);
        if (runOpt.isEmpty()) {
            return "redirect:/admin/runs/" + runId + "?export=run-not-found";
        }
        CrawlRunSummary run = runOpt.get();
        if (run.datasetName() == null || run.datasetName().isBlank() || run.datasetVersion() <= 0) {
            return "redirect:/admin/runs/" + runId + "?export=dataset-missing";
        }
        DatasetExportFormat resolvedFormat;
        try {
            resolvedFormat = DatasetExportFormat.fromString(format);
        } catch (Exception e) {
            return "redirect:/admin/runs/" + runId + "?export=invalid-format";
        }
        DatasetExportJobResult export = exportService.requestExport(
                run.datasetName(),
                run.datasetVersion(),
                resolvedFormat,
                false
        );
        return "redirect:/admin/runs/" + runId + "?export=" + export.exportId();
    }

    private void addCrawlReadinessModel(AdminCrawlForm form, Model model) {
        List<String> seeds = parseList(form == null ? "" : form.getSeeds());
        SeedValidation validation = validateSeeds(seeds);
        List<String> validSeeds = validation.validSeeds();
        List<String> blockedHosts = blockedSeedHosts(validSeeds);
        List<String> allowedHosts = allowedSeedHosts(validSeeds, blockedHosts);
        model.addAttribute("readinessValidSeeds", validSeeds.size());
        model.addAttribute("readinessInvalidSeeds", validation.invalidSeeds().size());
        model.addAttribute("readinessBlockedHosts", blockedHosts);
        model.addAttribute("readinessAllowedHosts", allowedHosts);
        model.addAttribute("readinessStrictCompliance", sourceRegistryService.isEnabled() && sourceRegistryService.isStrictMode());
        model.addAttribute("readinessReady", !validSeeds.isEmpty() && blockedHosts.isEmpty());
    }

    private List<String> blockedSeedHosts(List<String> seeds) {
        if (seeds == null || seeds.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> blocked = new LinkedHashSet<>();
        for (String seed : seeds) {
            String host = hostOf(seed);
            if (!host.isBlank() && !sourceRegistryService.isHostAllowed(host)) {
                blocked.add(host);
            }
        }
        return new ArrayList<>(blocked);
    }

    private List<String> allowedSeedHosts(List<String> seeds, List<String> blockedHosts) {
        LinkedHashSet<String> allowed = new LinkedHashSet<>();
        Set<String> blocked = new LinkedHashSet<>(blockedHosts == null ? List.of() : blockedHosts);
        for (String seed : seeds) {
            String host = hostOf(seed);
            if (!host.isBlank() && !blocked.contains(host)) {
                allowed.add(host);
            }
        }
        return new ArrayList<>(allowed);
    }

    private static String hostOf(String rawUrl) {
        try {
            URI uri = URI.create(safe(rawUrl));
            return safe(uri.getHost()).toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    @GetMapping("/datasets")
    public String datasets(
            @RequestParam(value = "datasetName", required = false) String datasetName,
            @RequestParam(value = "mode", required = false) String mode,
            @RequestParam(value = "contentType", required = false) String contentType,
            @RequestParam(value = "hasPartNumber", required = false) String hasPartNumber,
            @RequestParam(value = "minScore", defaultValue = "0.0") double minScore,
            @RequestParam(value = "limit", defaultValue = "200") int limit,
            Model model
    ) {
        int safeLimit = Math.max(1, Math.min(1000, limit));
        double safeMinScore = Math.max(0d, Math.min(1d, minScore));
        List<AdminDatasetRegistryGroup> allDatasetRegistryGroups = artifactViewService.listDatasetRegistryGroups();
        List<String> datasetOptions = allDatasetRegistryGroups.stream()
                .map(AdminDatasetRegistryGroup::datasetName)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .toList();
        String selectedDatasetName = normalizeDatasetSelection(datasetName, datasetOptions);
        String normalizedMode = normalizeModeFilter(mode);
        String normalizedContentType = normalizeContentTypeFilter(contentType);
        String normalizedHasPartNumber = normalizeHasPartNumber(hasPartNumber);
        Boolean hasPartNumberFilter = switch (normalizedHasPartNumber) {
            case "yes" -> Boolean.TRUE;
            case "no" -> Boolean.FALSE;
            default -> null;
        };

        List<AdminDatasetCatalogRow> rows = artifactViewService.listDatasetRows(
                selectedDatasetName,
                normalizedMode,
                normalizedContentType,
                hasPartNumberFilter,
                safeMinScore,
                safeLimit
        );
        List<AdminDatasetRegistryGroup> datasetRegistryGroups = allDatasetRegistryGroups.stream()
                .filter(group -> selectedDatasetName.isBlank() || group.datasetName().equalsIgnoreCase(selectedDatasetName))
                .toList();
        CrawlMetadataService.DatasetRegistryAvailability datasetRegistryAvailability = artifactViewService.datasetRegistryAvailability();
        String datasetsSourceMode = safeDefault(artifactViewService.datasetsSourceMode(), "db_first");
        boolean datasetsDbOnly = "db_only".equalsIgnoreCase(datasetsSourceMode);
        boolean datasetsDbEmpty = datasetRegistryAvailability.isEmpty();
        boolean showDatasetsSyncCta = datasetsDbOnly && datasetsDbEmpty && datasetRegistryGroups.isEmpty();
        List<DatasetSummary> datasetSummaries = metadataService.isEnabled()
                ? metadataService.listDatasets()
                : List.of();

        model.addAttribute("rows", rows);
        model.addAttribute("datasetSummaries", datasetSummaries);
        model.addAttribute("datasetRegistryGroups", datasetRegistryGroups);
        model.addAttribute("datasetOptions", datasetOptions);
        model.addAttribute("datasetName", selectedDatasetName);
        model.addAttribute("mode", normalizedMode);
        model.addAttribute("contentType", normalizedContentType);
        model.addAttribute("hasPartNumber", normalizedHasPartNumber);
        model.addAttribute("minScore", safeMinScore);
        model.addAttribute("limit", safeLimit);
        model.addAttribute("datasetsSourceMode", datasetsSourceMode);
        model.addAttribute("datasetsAllowFallbackOnEmpty", artifactViewService.allowFallbackOnEmpty());
        model.addAttribute("datasetsDbReachable", datasetRegistryAvailability.reachable());
        model.addAttribute("datasetsDbTotal", datasetRegistryAvailability.totalDatasets());
        model.addAttribute("datasetsDbFailureReason", datasetRegistryAvailability.failureReason());
        model.addAttribute("showDatasetsSyncCta", showDatasetsSyncCta);
        model.addAttribute("contentTypes", List.of(
                "PRODUCT",
                "CATEGORY",
                "ARTICLE",
                "NAV",
                "FOOTER",
                "LEGAL",
                "CART_CHECKOUT",
                "NOISE",
                "UNKNOWN"
        ));
        return "admin/datasets";
    }

    @GetMapping("/datasets/data")
    @ResponseBody
    public List<AdminDatasetCatalogRow> datasetsData(
            @RequestParam(value = "datasetName", required = false) String datasetName,
            @RequestParam(value = "mode", required = false) String mode,
            @RequestParam(value = "contentType", required = false) String contentType,
            @RequestParam(value = "hasPartNumber", required = false) String hasPartNumber,
            @RequestParam(value = "minScore", defaultValue = "0.0") double minScore,
            @RequestParam(value = "limit", defaultValue = "200") int limit
    ) {
        int safeLimit = Math.max(1, Math.min(1000, limit));
        double safeMinScore = Math.max(0d, Math.min(1d, minScore));
        String normalizedDatasetName = normalizeDatasetFilter(datasetName);
        String normalizedMode = normalizeModeFilter(mode);
        String normalizedContentType = normalizeContentTypeFilter(contentType);
        String normalizedHasPartNumber = normalizeHasPartNumber(hasPartNumber);
        Boolean hasPartNumberFilter = switch (normalizedHasPartNumber) {
            case "yes" -> Boolean.TRUE;
            case "no" -> Boolean.FALSE;
            default -> null;
        };
        return artifactViewService.listDatasetRows(
                normalizedDatasetName,
                normalizedMode,
                normalizedContentType,
                hasPartNumberFilter,
                safeMinScore,
                safeLimit
        );
    }

    @GetMapping(value = "/files/view", produces = MediaType.TEXT_PLAIN_VALUE)
    @ResponseBody
    public ResponseEntity<String> viewArtifactFile(
            @RequestParam("path") String path,
            @RequestParam(value = "maxChars", defaultValue = "200000") int maxChars
    ) {
        return artifactViewService.readAllowedFile(path, maxChars)
                .map(body -> ResponseEntity.ok()
                        .contentType(MediaType.TEXT_PLAIN)
                        .header("Cache-Control", "no-store")
                        .body(body))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private CrawlRequest toRequest(AdminCrawlForm form, List<String> terms, List<String> seeds) {
        CrawlRequest request = new CrawlRequest();
        request.setTerms(terms == null ? List.of() : terms);
        request.setSeeds(seeds == null ? List.of() : seeds);
        request.setDatasetName(safe(form.getDatasetName()));
        request.setDatasetOwner(safe(form.getDatasetOwner()));
        request.setOutputPath(safeDefault(form.getOutputPath(), "datasets/{dataset}-{version}.jsonl"));
        request.setMaxPages(Math.max(1, form.getMaxPages()));
        request.setMaxDepth(Math.max(0, form.getMaxDepth()));
        request.setDelayMs(Math.max(0, form.getDelayMs()));
        request.setMaxRetries(Math.max(0, form.getMaxRetries()));
        request.setSameHostOnly(form.isSameHostOnly());
        request.setUseSitemaps(form.isUseSitemaps());
        request.setEnforceQualityGate(form.isEnforceQualityGate());
        request.setExtractors(parseList(form.getExtractors()));
        request.setAllowedPathPrefixes(parseList(form.getAllowedPathPrefixes()));
        request.setBlockedPathPrefixes(parseList(form.getBlockedPathPrefixes()));
        request.setCrawlMode(CrawlMode.fromString(form.getCrawlMode(), CrawlMode.DISCOVER));
        request.setMaxProductCandidates(Math.max(1, form.getMaxProductCandidates()));
        request.setMaxProductDetails(Math.max(1, form.getMaxProductDetails()));
        request.setCrawlProfile(safeDefault(form.getCrawlProfile(), "default"));
        request.setTarget(safeDefault(form.getTarget(), "generic"));
        request.setDatasetKey(safe(form.getDatasetKey()));
        request.setStateNamespaceMode(safeDefault(form.getStateNamespaceMode(), "DATASET"));
        request.setPersistState(form.isPersistState());
        request.setResumeCrawl(form.isResumeCrawl());
        request.setStateDir(resolveStateDir(form, request));
        request.setFrontierSnapshotEnabled(true);
        request.setOutputPathVersioned(true);
        return request;
    }

    private CrawlRequest toRequest(AdminCrawlForm form, TermsResolution terms, List<String> seeds) {
        CrawlRequest request = toRequest(form, terms == null ? List.of() : terms.effectiveTerms(), seeds);
        request.setTermsSource(terms == null ? "" : terms.source());
        request.setTermsEffectiveCount(terms == null ? 0 : terms.effectiveTerms().size());
        return request;
    }

    private static TermsResolution resolveTerms(List<String> formTerms, List<String> bankTerms) {
        LinkedHashSet<String> effective = new LinkedHashSet<>();
        if (formTerms != null) {
            effective.addAll(formTerms);
        }
        int formCount = effective.size();
        if (bankTerms != null) {
            effective.addAll(bankTerms);
        }
        int bankCount = bankTerms == null ? 0 : bankTerms.size();
        String source;
        if (formCount > 0 && bankCount > 0) {
            source = "BOTH";
        } else if (formCount > 0) {
            source = "FORM";
        } else if (bankCount > 0) {
            source = "BANK";
        } else {
            source = "NONE";
        }
        return new TermsResolution(new ArrayList<>(effective), source);
    }

    private static String resolveStateDir(AdminCrawlForm form, CrawlRequest request) {
        String explicit = safe(form == null ? "" : form.getStateDir());
        if (!explicit.isBlank()) {
            return explicit;
        }
        String namespace = safeDefault(form == null ? "" : form.getStateNamespaceMode(), "DATASET").toUpperCase(Locale.ROOT);
        String datasetKey = safe(request == null ? "" : request.getDatasetKey());
        if (datasetKey.isBlank()) {
            String datasetName = safe(request == null ? "" : request.getDatasetName());
            if (!datasetName.isBlank()) {
                datasetKey = datasetName + ":" + safeDefault(request.getCrawlProfile(), "default")
                        + ":" + safeDefault(request.getTarget(), "generic")
                        + ":" + (request.getCrawlMode() == null ? "DISCOVER" : request.getCrawlMode().name());
            }
        }
        if ("EPHEMERAL".equals(namespace)) {
            return ".crawler-state/ephemeral/" + compactHash(String.join("|", request == null ? List.of() : request.getSeeds()));
        }
        if ("SEED_HASH".equals(namespace)) {
            return ".crawler-state/seeds/" + compactHash(String.join("|", request == null ? List.of() : request.getSeeds()));
        }
        String normalizedKey = sanitizePathSegment(datasetKey.isBlank() ? "dataset-default" : datasetKey);
        return ".crawler-state/datasets/" + normalizedKey;
    }

    private static RequestOptimization optimizeRequest(CrawlRequest request) {
        if (request == null) {
            return new RequestOptimization(null, List.of(), List.of());
        }

        List<String> removedSeeds = new ArrayList<>();
        List<String> adjustments = new ArrayList<>();
        List<String> normalizedSeeds = normalizeExecutableSeeds(request, removedSeeds);
        if (!normalizedSeeds.isEmpty() && normalizedSeeds.size() != request.getSeeds().size()) {
            request.setSeeds(normalizedSeeds);
            adjustments.add("Removed seeds that were outside executable scope after canonicalization");
        }

        if (request.getCrawlMode() == CrawlMode.PRODUCT_DETAIL) {
            if (request.isUseSitemaps()) {
                request.setUseSitemaps(false);
                adjustments.add("Disabled sitemap discovery for PRODUCT_DETAIL runs");
            }
            if (request.getSeeds() != null && request.getSeeds().size() > 1) {
                if (request.isResumeCrawl()) {
                    request.setResumeCrawl(false);
                    adjustments.add("Disabled resumeCrawl for multi-seed PRODUCT_DETAIL");
                }
                String namespace = safeDefault(request.getStateNamespaceMode(), "DATASET").toUpperCase(Locale.ROOT);
                if (!"SEED_HASH".equals(namespace)) {
                    request.setStateNamespaceMode("SEED_HASH");
                    adjustments.add("Switched state namespace to SEED_HASH for multi-seed PRODUCT_DETAIL");
                }
                request.setStateDir(".crawler-state/jobs/" + compactHash(String.join("|", request.getSeeds())));
                adjustments.add("Isolated state directory for this multi-seed PRODUCT_DETAIL run");
            }
        }

        return new RequestOptimization(request, removedSeeds, adjustments);
    }

    private static List<String> normalizeExecutableSeeds(CrawlRequest request, List<String> removedSeeds) {
        if (request == null || request.getSeeds() == null || request.getSeeds().isEmpty()) {
            return List.of();
        }

        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(
                request.getAllowedQueryParameters(),
                request.isDropQueryParameters()
        );
        ScopePolicy scopePolicy = new ScopePolicy(
                request.getAllowedPathPrefixes(),
                request.getBlockedPathContains(),
                request.getBlockedPathPrefixes(),
                request.getBlockedPathRegexes(),
                request.getPathBucketLimits()
        );

        Set<String> executableSeeds = new LinkedHashSet<>();
        for (String seed : request.getSeeds()) {
            String raw = safe(seed);
            if (raw.isBlank()) {
                continue;
            }
            String canonical = canonicalizer.canonicalize(raw);
            if (canonical.isBlank() || !scopePolicy.isAllowed(canonical)) {
                removedSeeds.add(raw);
                continue;
            }
            executableSeeds.add(canonical);
        }
        return new ArrayList<>(executableSeeds);
    }

    private static String compactHash(String value) {
        String source = value == null ? "" : value;
        String hash = Integer.toHexString(source.hashCode());
        return hash.length() > 0 ? hash : "0";
    }

    private static String sanitizePathSegment(String value) {
        String normalized = safe(value).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\-_.]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+", "")
                .replaceAll("-+$", "");
        return normalized.isBlank() ? "default" : normalized;
    }

    private static List<String> parseList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String[] parts = raw.split("[,\\n\\r\\t;]");
        Set<String> out = new LinkedHashSet<>();
        for (String part : parts) {
            if (part == null) {
                continue;
            }
            String normalized = part.trim();
            if (!normalized.isBlank()) {
                out.add(normalized);
            }
        }
        return new ArrayList<>(out);
    }

    private static SeedValidation validateSeeds(List<String> seeds) {
        if (seeds == null || seeds.isEmpty()) {
            return new SeedValidation(List.of(), List.of());
        }
        UrlCanonicalizer canonicalizer = new UrlCanonicalizer(List.of(), false);
        Set<String> valid = new LinkedHashSet<>();
        Set<String> invalid = new LinkedHashSet<>();
        for (String seed : seeds) {
            String value = safe(seed);
            if (value.isBlank()) {
                continue;
            }
            UrlCanonicalizer.CanonicalizationResult result = canonicalizer.canonicalizeDetailed(value);
            if (result != null && result.accepted()) {
                valid.add(result.canonicalUrl());
            } else {
                invalid.add(value);
            }
        }
        return new SeedValidation(new ArrayList<>(valid), new ArrayList<>(invalid));
    }

    private String prettyRequestJson(String runId) {
        try {
            Optional<CrawlRequest> requestOpt = metadataService.loadRequestForRun(runId);
            if (requestOpt.isEmpty()) {
                return "";
            }
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(requestOpt.get());
        } catch (Exception e) {
            return "";
        }
    }

    private static CrawlRunSummary liveFallback(String runId, LiveRunProgress live) {
        if (live == null) {
            return new CrawlRunSummary(
                    runId,
                    "",
                    0,
                    "UNKNOWN",
                    0,
                    0,
                    "",
                    "",
                    null,
                    null,
                    null,
                    null,
                    null
            );
        }
        return new CrawlRunSummary(
                runId,
                live.datasetName(),
                live.datasetVersion(),
                live.status(),
                Math.toIntExact(Math.max(0L, live.fetched())),
                Math.toIntExact(Math.max(0L, live.chunksWritten())),
                "",
                live.error(),
                live.startedAt(),
                live.finishedAt(),
                null,
                null,
                null
        );
    }

    private static String safe(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    private static String safeDefault(String value, String fallback) {
        String normalized = safe(value);
        return normalized.isBlank() ? fallback : normalized;
    }

    private static String normalizeModeFilter(String value) {
        String normalized = safe(value).trim().toUpperCase(Locale.ROOT);
        if ("DISCOVER".equals(normalized) || "COMPATIBLE".equals(normalized)) {
            return normalized;
        }
        return "";
    }

    private static String normalizeContentTypeFilter(String value) {
        String normalized = safe(value).trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "PRODUCT", "CATEGORY", "ARTICLE", "NAV", "FOOTER", "LEGAL", "CART_CHECKOUT", "NOISE", "UNKNOWN" -> normalized;
            default -> "";
        };
    }

    private static String normalizeHasPartNumber(String value) {
        String normalized = safe(value).trim().toLowerCase(Locale.ROOT);
        if ("yes".equals(normalized) || "no".equals(normalized)) {
            return normalized;
        }
        return "";
    }

    private static String normalizeDatasetFilter(String value) {
        String normalized = safe(value).trim();
        return normalized.isBlank() ? "" : normalized;
    }

    private static String normalizeDatasetSelection(String requested, List<String> options) {
        if (options == null || options.isEmpty()) {
            return "";
        }
        String normalizedRequested = normalizeDatasetFilter(requested);
        if (normalizedRequested.isBlank()) {
            return options.get(0);
        }
        for (String option : options) {
            if (option != null && option.equalsIgnoreCase(normalizedRequested)) {
                return option;
            }
        }
        return options.get(0);
    }

    private List<AdminRunViewRow> loadAdminRunRows(String dataset, String status, int limit) {
        List<AdminRunViewRow> fileRows = artifactViewService.listRunRows(dataset, status, limit);
        List<AdminRunViewRow> merged = artifactViewService.mergeWithMetadataRuns(
                fileRows,
                adminOpsService.listRuns(dataset, status, limit),
                limit
        );
        List<LiveRunProgress> liveRuns = telemetryService.latest(Math.max(200, limit));
        LinkedHashMap<String, AdminRunViewRow> byRunId = new LinkedHashMap<>();
        for (AdminRunViewRow row : merged) {
            if (row == null) {
                continue;
            }
            byRunId.put(runKey(row.runId(), row.outputPath(), row.datasetVersion()), row);
        }
        if (liveRuns != null) {
            for (LiveRunProgress live : liveRuns) {
                if (live == null) {
                    continue;
                }
                AdminRunViewRow liveRow = toRunViewRow(live);
                if (!matchesRunFilters(liveRow, dataset, status)) {
                    continue;
                }
                String key = runKey(liveRow.runId(), liveRow.outputPath(), liveRow.datasetVersion());
                byRunId.putIfAbsent(key, liveRow);
            }
        }
        return byRunId.values().stream()
                .sorted(Comparator.comparing(AdminConsoleController::sortInstantForRun).reversed())
                .limit(Math.max(1, limit))
                .toList();
    }

    private static AdminRunViewRow toRunViewRow(LiveRunProgress live) {
        String runId = safe(live == null ? null : live.runId());
        String status = safe(live == null ? null : live.status());
        String normalizedStatus = status.isBlank() ? "UNKNOWN" : status.toUpperCase(Locale.ROOT);
        return new AdminRunViewRow(
                runId,
                safe(live == null ? null : live.datasetName()),
                Math.max(0, live == null ? 0 : live.datasetVersion()),
                "",
                normalizedStatus,
                safe(live == null ? null : live.startedAt()),
                safe(live == null ? null : live.finishedAt()),
                Math.max(0L, live == null ? 0L : live.fetched()),
                Math.max(0L, live == null ? 0L : live.chunksWritten()),
                "",
                "",
                null,
                null,
                "",
                "",
                "",
                looksLikeUuid(runId),
                false
        );
    }

    private static boolean matchesRunFilters(AdminRunViewRow row, String dataset, String status) {
        if (row == null) {
            return false;
        }
        String datasetNeedle = safe(dataset).trim().toLowerCase(Locale.ROOT);
        if (!datasetNeedle.isBlank()) {
            String haystack = (
                    safe(row.datasetName()) + " " +
                            safe(row.outputPath()) + " " +
                            safe(row.manifestPath())
            ).toLowerCase(Locale.ROOT);
            if (!haystack.contains(datasetNeedle)) {
                return false;
            }
        }
        String statusNeedle = safe(status).trim().toLowerCase(Locale.ROOT);
        if (!statusNeedle.isBlank()) {
            String haystack = (
                    safe(row.status()) + " " +
                            safe(row.gateStatus())
            ).toLowerCase(Locale.ROOT);
            if (!haystack.contains(statusNeedle)) {
                return false;
            }
        }
        return true;
    }

    private static String runKey(String runId, String outputPath, int datasetVersion) {
        String normalizedRunId = safe(runId);
        String normalizedOut = safe(outputPath).toLowerCase(Locale.ROOT);
        if (!normalizedRunId.isBlank() && !normalizedOut.isBlank()) {
            return "run:" + normalizedRunId + "|out:" + normalizedOut;
        }
        if (!normalizedRunId.isBlank()) {
            return "run:" + normalizedRunId;
        }
        if (!normalizedOut.isBlank()) {
            return "out:" + normalizedOut;
        }
        return "version:" + Math.max(0, datasetVersion);
    }

    private static boolean looksLikeUuid(String value) {
        String normalized = safe(value).toLowerCase(Locale.ROOT);
        return normalized.matches("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
    }

    private static Instant sortInstantForRun(AdminRunViewRow row) {
        if (row == null) {
            return Instant.EPOCH;
        }
        Instant started = parseIso(row.startedAt());
        if (started != null) {
            return started;
        }
        Instant ended = parseIso(row.endedAt());
        if (ended != null) {
            return ended;
        }
        return Instant.EPOCH;
    }

    private static Instant parseIso(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private NormalizationPreviewData normalizeRunChunks(String runId, int sample, boolean persist) {
        int safeSample = Math.max(1, Math.min(1000, sample));
        List<RunChunkSample> chunks = metadataService.listRunChunks(runId, safeSample);
        List<NormalizationInput> inputs = new ArrayList<>();
        int index = 1;
        int emptyChunkText = 0;
        for (RunChunkSample chunk : chunks) {
            String chunkText = safe(chunk.chunkText());
            if (chunkText.isBlank()) {
                emptyChunkText++;
            }
            inputs.add(new NormalizationInput(
                    runId,
                    "chunk-" + index++,
                    safe(chunk.url()),
                    safe(chunk.title()),
                    "text/plain",
                    "",
                    chunkText
            ));
        }
        log.info(
                "normalization_input_build source=admin runId={} requestedSample={} chunksFetched={} inputsTotal={} emptyChunkText={}",
                safe(runId),
                safeSample,
                chunks.size(),
                inputs.size(),
                emptyChunkText
        );
        NormalizationRunExecution execution = normalizationRunService.execute(runId, "", List.of(), inputs, persist);
        return new NormalizationPreviewData(execution, chunks.size());
    }

    private record NormalizationPreviewData(
            NormalizationRunExecution execution,
            int chunkCount
    ) {
    }

    private record SeedValidation(
            List<String> validSeeds,
            List<String> invalidSeeds
    ) {
    }

    private record RequestOptimization(
            CrawlRequest request,
            List<String> removedSeeds,
            List<String> adjustments
    ) {
    }

    private record TermsResolution(
            List<String> effectiveTerms,
            String source
    ) {
    }
}
