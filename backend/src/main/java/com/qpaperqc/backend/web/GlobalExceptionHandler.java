package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.UploadLimits;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.LinkedHashMap;
import java.util.Map;

// Controller-local @ExceptionHandler methods still take priority when present (e.g.
// PlatformTenantController's broad Exception.class handler) — this only fills the gap for
// controllers with none. Without this, an unhandled MethodArgumentNotValidException falls
// through to DefaultHandlerExceptionResolver's response.sendError(400), which triggers an
// internal /error forward that Spring Security re-evaluates and rejects as 403 (since /error
// isn't a recognized authenticated route) — silently turning a validation error into a
// misleading, bodyless "Forbidden".
@RestControllerAdvice
public class GlobalExceptionHandler {

    private final DataSize maxUploadSize;

    public GlobalExceptionHandler(@Value("${spring.servlet.multipart.max-file-size}") DataSize maxUploadSize) {
        this.maxUploadSize = maxUploadSize;
    }

    /**
     * An oversized upload is rejected while the request is still being read — before any
     * controller is chosen — so a controller-local handler never sees it, and without this it
     * surfaces as a bodyless error the screens can only report as "Could not receive this
     * manuscript". Applies to every upload endpoint.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(Map.of("error",
                "Maximum File Size Exceeded — the limit is " + maxUploadSize.toMegabytes() + " MB."));
    }

    /** A per-upload limit (e.g. 40 MB for a manuscript) below the servlet-wide ceiling — see UploadLimits. */
    @ExceptionHandler(UploadLimits.FileTooLargeException.class)
    public ResponseEntity<Map<String, String>> handleFileTooLarge(UploadLimits.FileTooLargeException ex) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            errors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errors);
    }
}
