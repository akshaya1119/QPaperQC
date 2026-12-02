package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.MasterContentTransferService;
import com.qpaperqc.backend.web.dto.MasterContentBatchResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.NoSuchElementException;

/**
 * The "Master Content" bridge screen — Administrator + Operator only, same write-path shape as
 * Digital Typing / Error Processing. See {@link MasterContentTransferService}'s javadoc for why
 * this exists.
 */
@RestController
@RequestMapping("/api/v1/tenant/master-content")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class MasterContentTransferController {

    private final MasterContentTransferService transferService;

    public MasterContentTransferController(MasterContentTransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping("/{transactionId}/transfer")
    public ResponseEntity<MasterContentBatchResponse> transfer(@PathVariable String transactionId,
                                                                Authentication authentication) {
        MasterContentBatchResponse response = transferService.transfer(transactionId, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{transactionId}/latest")
    public ResponseEntity<MasterContentBatchResponse> latest(@PathVariable String transactionId) {
        return transferService.getLatestBatch(transactionId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }
}
