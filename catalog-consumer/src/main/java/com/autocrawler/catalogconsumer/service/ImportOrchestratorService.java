package com.autocrawler.catalogconsumer.service;

import com.autocrawler.catalogconsumer.dto.ImportRequestDto;
import com.autocrawler.catalogconsumer.dto.ImportRunDto;
import com.autocrawler.catalogconsumer.repository.ImportRunRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

@Service
public class ImportOrchestratorService {
    private final ImportDatasetJob importDatasetJob;
    private final ImportRunRepository importRunRepository;
    private final ExecutorService importExecutor;

    public ImportOrchestratorService(
            ImportDatasetJob importDatasetJob,
            ImportRunRepository importRunRepository,
            ExecutorService importExecutor
    ) {
        this.importDatasetJob = importDatasetJob;
        this.importRunRepository = importRunRepository;
        this.importExecutor = importExecutor;
    }

    public ImportRunDto startImport(ImportRequestDto request) {
        ImportCommand command = toCommand(request);
        var run = importDatasetJob.createQueuedRun(command);
        importExecutor.submit(() -> importDatasetJob.executeQueuedRun(run.getId(), command));
        return toDto(run);
    }

    public ImportRunDto runSynchronously(ImportRequestDto request) {
        ImportCommand command = toCommand(request);
        var run = importDatasetJob.createQueuedRun(command);
        importDatasetJob.executeQueuedRun(run.getId(), command);
        return getRun(run.getId());
    }

    public ImportRunDto getRun(UUID runId) {
        return importRunRepository.findById(runId).map(this::toDto).orElse(null);
    }

    public List<ImportRunDto> latestRuns() {
        return importRunRepository.findTop20ByOrderByStartedAtDesc().stream().map(this::toDto).toList();
    }

    private ImportCommand toCommand(ImportRequestDto request) {
        return new ImportCommand(
                request.getInputPath(),
                request.getDatasetName(),
                request.getDatasetVersion(),
                request.getMode(),
                request.isPersistRawRecords(),
                request.getTarget(),
                request.getSampleLimit()
        );
    }

    private ImportRunDto toDto(com.autocrawler.catalogconsumer.domain.entity.ImportRunEntity run) {
        return new ImportRunDto(
                run.getId(),
                run.getStatus(),
                run.getInputPath(),
                run.getLinesRead(),
                run.getRecordsParsed(),
                run.getRecordsRejected(),
                run.getCanonicalParts(),
                run.getRowsOutAll(),
                run.getRowsOutReady(),
                run.getErrorMessage(),
                run.getStartedAt(),
                run.getEndedAt()
        );
    }
}
