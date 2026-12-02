package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.UploadLimits;
import com.qpaperqc.backend.application.utility.PdfCompressionService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

/** Utility section — standalone tools that don't belong to any one manuscript. */
@RestController
@RequestMapping("/api/v1/tenant/utility")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class UtilityController {

    private final PdfCompressionService pdfCompressionService;

    public UtilityController(PdfCompressionService pdfCompressionService) {
        this.pdfCompressionService = pdfCompressionService;
    }

    /**
     * Returns the compressed PDF as a download; nothing is stored. The screen compares its size
     * with the original it sent — if nothing could be reduced, the original comes back unchanged.
     */
    @PostMapping(value = "/compress-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<byte[]> compressPdf(@RequestParam("file") MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Select a PDF file to compress.");
        }
        if (!MediaType.APPLICATION_PDF_VALUE.equals(file.getContentType())) {
            throw new IllegalArgumentException("Only PDF files can be compressed.");
        }
        UploadLimits.requireAtMost(file.getSize(), UploadLimits.COMPRESS_PDF_MAX_BYTES);

        File input = Files.createTempFile("qpaperqc-compress-in-", ".pdf").toFile();
        File output = null;
        try {
            file.transferTo(input);
            PdfCompressionService.Result result = pdfCompressionService.compress(input);
            output = result.file();
            byte[] bytes = Files.readAllBytes(output.toPath());

            String original = file.getOriginalFilename() == null ? "manuscript.pdf" : file.getOriginalFilename();
            String name = original.replaceFirst("(?i)\\.pdf$", "") + "-compressed.pdf";
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                    .body(bytes);
        } finally {
            Files.deleteIfExists(input.toPath());
            if (output != null) {
                Files.deleteIfExists(output.toPath());
            }
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleBusy(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IOException.class)
    public ResponseEntity<Map<String, String>> handleUnreadable(IOException ex) {
        return ResponseEntity.badRequest().body(Map.of("error",
                "This PDF could not be read — it may be damaged or password-protected."));
    }
}
