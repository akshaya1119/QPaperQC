package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.application.idml.CoverPageDesignService;
import com.qpaperqc.backend.application.idml.JumblingIdmlAssemblyService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingExportBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingExportCopy;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingExportBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingExportCopyRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Hands the jumbled IDML copies back to the user — one copy, or every copy of an export as one ZIP.
 * The copies are written to the server by {@link JumblingExportAssemblyService}; until now they
 * could only be fetched by someone with server access.
 */
@Service
public class JumblingExportDownloadService {

    /** The latest export of a manuscript's jumbling, for the download buttons. */
    public record ExportSummary(UUID batchId, OffsetDateTime exportedAt, String exportedBy, List<CopySummary> copies) {
    }

    public record CopySummary(UUID copyId, int copyIndex, String filename, boolean success, String error) {
    }

    public record DownloadFile(String filename, byte[] bytes) {
    }

    private final JumblingExportBatchRepository batchRepository;
    private final JumblingExportCopyRepository copyRepository;
    private final FileStorageService fileStorageService;
    private final CoverPageDesignService coverPageDesignService;
    private final JumblingIdmlAssemblyService assemblyService;

    public JumblingExportDownloadService(JumblingExportBatchRepository batchRepository,
                                         JumblingExportCopyRepository copyRepository,
                                         FileStorageService fileStorageService,
                                         CoverPageDesignService coverPageDesignService,
                                         JumblingIdmlAssemblyService assemblyService) {
        this.batchRepository = batchRepository;
        this.copyRepository = copyRepository;
        this.fileStorageService = fileStorageService;
        this.coverPageDesignService = coverPageDesignService;
        this.assemblyService = assemblyService;
    }

    @Transactional(readOnly = true)
    public Optional<ExportSummary> latest(String transactionId) {
        return batchRepository.findTopByRunTransactionIdOrderByExportedAtDesc(transactionId).map(batch -> new ExportSummary(
                batch.getId(), batch.getExportedAt(), batch.getExportedBy(),
                batch.getCopies().stream()
                        .map(c -> new CopySummary(c.getId(), c.getCopyIndex(), c.getFilename(), c.isSuccess(), c.getErrorMessage()))
                        .toList()));
    }

    /** One saved copy — only if it belongs to this manuscript. */
    @Transactional(readOnly = true)
    public DownloadFile copy(String transactionId, UUID copyId) {
        JumblingExportCopy copy = copyRepository.findById(copyId)
                .filter(c -> transactionId.equals(c.getBatch().getRun().getTransactionId()))
                .orElseThrow(() -> new NoSuchElementException("Copy not found: " + copyId));
        CoverPageDesignService.ResolvedCoverPages coverPages = coverPageDesignService.resolveForExport(transactionId);
        byte[] bytes = assemblyService.applyCoverPages(
                read(copy), copy.getSeries(), copy.getHeader(), copy.getFooter(), copy.getCopyIndex(), coverPages);
        return new DownloadFile(copy.getFilename(), bytes);
    }

    /** Every successfully saved copy of an export, as one ZIP. */
    @Transactional(readOnly = true)
    public DownloadFile zip(String transactionId, UUID batchId) {
        JumblingExportBatch batch = batchOf(transactionId, batchId);
        CoverPageDesignService.ResolvedCoverPages coverPages = coverPageDesignService.resolveForExport(transactionId);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int written = 0;
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            Set<String> names = new HashSet<>();
            for (JumblingExportCopy copy : batch.getCopies()) {
                if (!copy.isSuccess() || copy.getStoragePath() == null) {
                    continue;
                }
                byte[] bytes = assemblyService.applyCoverPages(
                        read(copy), copy.getSeries(), copy.getHeader(), copy.getFooter(), copy.getCopyIndex(), coverPages);
                zip.putNextEntry(new ZipEntry(uniqueName(copy.getFilename(), names)));
                zip.write(bytes);
                zip.closeEntry();
                written++;
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not build the ZIP of jumbled copies", e);
        }
        if (written == 0) {
            throw new IllegalStateException("This export has no successfully saved copies to download");
        }
        return new DownloadFile(transactionId + "-jumbled-copies.zip", out.toByteArray());
    }

    private JumblingExportBatch batchOf(String transactionId, UUID batchId) {
        JumblingExportBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new NoSuchElementException("Export not found: " + batchId));
        if (!transactionId.equals(batch.getRun().getTransactionId())) {
            throw new NoSuchElementException("Export not found: " + batchId);
        }
        return batch;
    }

    private byte[] read(JumblingExportCopy copy) {
        if (!copy.isSuccess() || copy.getStoragePath() == null) {
            throw new IllegalStateException("Copy " + copy.getCopyIndex() + " was not saved"
                    + (copy.getErrorMessage() == null ? "" : ": " + copy.getErrorMessage()));
        }
        return fileStorageService.read(copy.getStoragePath());
    }

    private static String uniqueName(String filename, Set<String> taken) {
        String name = filename;
        int n = 2;
        while (!taken.add(name)) {
            int dot = filename.lastIndexOf('.');
            name = dot > 0 ? filename.substring(0, dot) + " (" + n + ")" + filename.substring(dot) : filename + " (" + n + ")";
            n++;
        }
        return name;
    }
}
