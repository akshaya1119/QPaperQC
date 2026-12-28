package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.application.idml.CoverPageDesignService;
import com.qpaperqc.backend.application.idml.JumblingIdmlAssemblyService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.IdmlImportBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingExportBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingExportCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlImportBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingExportBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingRunRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.JumblingExportStartRequest;
import com.qpaperqc.backend.web.dto.JumblingExportStartResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

/**
 * Orchestrates "Start" in the Export popup: requires the latest run to be {@link
 * JumblingRun#getAcceptedBy() accepted} first, physically reassembles each requested copy via
 * {@link JumblingIdmlAssemblyService}, and saves each one to disk under the filename the user gave
 * it. One copy's failure doesn't abort the batch — every attempt is recorded, success or not.
 */
@Service
public class JumblingExportAssemblyService {

    private static final String REQUIRED_EXTENSION = ".idml";

    private final JumblingRunRepository jumblingRunRepository;
    private final IdmlImportBatchRepository idmlImportBatchRepository;
    private final JumblingExportBatchRepository jumblingExportBatchRepository;
    private final JumblingIdmlAssemblyService assemblyService;
    private final FileStorageService fileStorageService;
    private final CoverPageDesignService coverPageDesignService;

    public JumblingExportAssemblyService(JumblingRunRepository jumblingRunRepository,
                                          IdmlImportBatchRepository idmlImportBatchRepository,
                                          JumblingExportBatchRepository jumblingExportBatchRepository,
                                          JumblingIdmlAssemblyService assemblyService,
                                          FileStorageService fileStorageService,
                                          CoverPageDesignService coverPageDesignService) {
        this.jumblingRunRepository = jumblingRunRepository;
        this.idmlImportBatchRepository = idmlImportBatchRepository;
        this.jumblingExportBatchRepository = jumblingExportBatchRepository;
        this.assemblyService = assemblyService;
        this.fileStorageService = fileStorageService;
        this.coverPageDesignService = coverPageDesignService;
    }

    @Transactional
    public JumblingExportStartResponse startExport(String transactionId, JumblingExportStartRequest request, String actorUsername) {
        JumblingRun run = jumblingRunRepository.findTopByTransactionIdOrderByGeneratedAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No jumbling run found for " + transactionId));
        if (run.getAcceptedBy() == null) {
            throw new IllegalStateException("This jumbling run hasn't been accepted yet — click Accept before exporting");
        }

        IdmlImportBatch importBatch = idmlImportBatchRepository.findTopByTransactionIdOrderByImportedAtDesc(transactionId)
                .orElseThrow(() -> new NoSuchElementException(
                        "No corrected IDML has been imported yet for " + transactionId));
        byte[] donorBytes = fileStorageService.read(importBatch.getStoragePath());
        CoverPageDesignService.ResolvedCoverPages baseCoverPages = coverPageDesignService.resolveForExport(transactionId);

        Map<Integer, JumblingRunCopy> copiesByIndex = run.getCopies().stream()
                .collect(Collectors.toMap(JumblingRunCopy::getCopyIndex, c -> c));

        String subfolder = fileStorageService.sanitizeSubfolderSegment(request.destinationSubfolder());
        String baseDir = "idml-jumbling-exports/" + TenantContext.get() + "/" + transactionId
                + (subfolder.isEmpty() ? "" : "/" + subfolder);

        JumblingExportBatch batch = new JumblingExportBatch();
        batch.setRun(run);
        batch.setDestinationSubfolder(request.destinationSubfolder());
        batch.setExportedBy(actorUsername);

        List<JumblingExportStartResponse.CopyExportResult> results = new ArrayList<>();
        for (JumblingExportStartRequest.CopyExportInput input : request.copies()) {
            JumblingExportCopy copyRecord = new JumblingExportCopy();
            copyRecord.setCopyIndex(input.copyIndex());
            copyRecord.setFilename(input.filename());
            copyRecord.setSeries(input.series());
            copyRecord.setHeader(input.header());
            copyRecord.setFooter(input.footer());

            JumblingRunCopy runCopy = copiesByIndex.get(input.copyIndex());
            if (runCopy == null) {
                copyRecord.setSuccess(false);
                copyRecord.setErrorMessage("No generated copy with index " + input.copyIndex() + " on this run");
            } else {
                try {
                    CoverPageDesignService.ResolvedCoverPages copyCoverPages = null;
                    if (baseCoverPages != null && baseCoverPages.hasAny()) {
                        String effectiveSeries = resolveCopySeries(input.series(), input.copyIndex(), baseCoverPages.design().availableSeries());
                        copyCoverPages = new CoverPageDesignService.ResolvedCoverPages(
                                baseCoverPages.includeFront(),
                                baseCoverPages.includeBack(),
                                baseCoverPages.design().forSeries(effectiveSeries, input.header(), input.footer())
                        );
                    }
                    byte[] assembled = assemblyService.assemble(donorBytes, runCopy,
                            importBatch.getFrontCoverPageCount(), importBatch.getBackCoverPageCount(), copyCoverPages);
                    FileStorageService.StoredFile stored = fileStorageService.storeBytesWithName(
                            assembled, baseDir, input.filename(), REQUIRED_EXTENSION);
                    copyRecord.setStoragePath(stored.relativePath());
                    copyRecord.setSuccess(true);
                } catch (RuntimeException e) {
                    copyRecord.setSuccess(false);
                    copyRecord.setErrorMessage(e.getMessage());
                }
            }

            batch.addCopy(copyRecord);
        }

        JumblingExportBatch saved = jumblingExportBatchRepository.saveAndFlush(batch);
        // After saving, so each result carries its copy's id — the screen downloads by it.
        for (JumblingExportCopy copyRecord : saved.getCopies()) {
            results.add(new JumblingExportStartResponse.CopyExportResult(copyRecord.getId().toString(),
                    copyRecord.getCopyIndex(), copyRecord.getFilename(), copyRecord.isSuccess(),
                    copyRecord.getStoragePath(), copyRecord.getErrorMessage()));
        }

        return new JumblingExportStartResponse(saved.getId().toString(), results);
    }

    private static String resolveCopySeries(String requestedSeries, int copyIndex, List<String> availableSeries) {
        if (requestedSeries != null && !requestedSeries.isBlank()) {
            return requestedSeries.trim().toUpperCase();
        }
        List<String> list = (availableSeries == null || availableSeries.isEmpty())
                ? List.of("A", "B", "C", "D")
                : availableSeries;
        if (copyIndex >= 1 && copyIndex <= list.size()) {
            return list.get(copyIndex - 1);
        }
        return list.get(0);
    }
}
