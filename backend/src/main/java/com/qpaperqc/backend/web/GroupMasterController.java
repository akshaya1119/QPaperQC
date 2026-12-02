package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.GroupMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.GroupMaster;
import com.qpaperqc.backend.web.dto.GroupMasterResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenant/groups")
public class GroupMasterController {

    private final GroupMasterService groupMasterService;

    public GroupMasterController(GroupMasterService groupMasterService) {
        this.groupMasterService = groupMasterService;
    }

    @GetMapping
    public List<GroupMasterResponse> list() {
        return groupMasterService.list().stream().map(this::toResponse).toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<GroupMasterResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(toResponse(groupMasterService.get(id)));
    }

    @GetMapping("/{id}/logo")
    public ResponseEntity<byte[]> logo(@PathVariable UUID id) {
        GroupMaster group = groupMasterService.get(id);
        if (group.getLogoPath() == null) {
            return ResponseEntity.notFound().build();
        }

        MediaType contentType = group.getLogoContentType() != null
                ? MediaType.parseMediaType(group.getLogoContentType())
                : MediaType.APPLICATION_OCTET_STREAM;

        return ResponseEntity.ok().contentType(contentType).body(groupMasterService.readLogo(group));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<GroupMasterResponse> create(
            @RequestParam String groupName,
            @RequestParam String groupCode,
            @RequestParam(required = false) String contact,
            @RequestParam(required = false) String address,
            @RequestParam(value = "logo", required = false) MultipartFile logo,
            Authentication authentication) {
        GroupMaster created = groupMasterService.create(groupName, groupCode, contact, address, logo, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping(value = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<GroupMasterResponse> update(
            @PathVariable UUID id,
            @RequestParam String groupName,
            @RequestParam String groupCode,
            @RequestParam(required = false) String contact,
            @RequestParam(required = false) String address,
            @RequestParam(value = "logo", required = false) MultipartFile logo,
            Authentication authentication) {
        GroupMaster updated = groupMasterService.update(id, groupName, groupCode, contact, address, logo, authentication.getName());
        return ResponseEntity.ok(toResponse(updated));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleTooLarge() {
        return ResponseEntity.badRequest().body(Map.of("error", "Logo file is too large (max 5MB)"));
    }

    private GroupMasterResponse toResponse(GroupMaster group) {
        String logoUrl = group.getLogoPath() != null ? "/api/v1/tenant/groups/" + group.getGroupId() + "/logo" : null;
        return new GroupMasterResponse(
                group.getGroupId(),
                group.getGroupName(),
                group.getGroupCode(),
                group.getContact(),
                group.getAddress(),
                logoUrl,
                group.getCreatedAt(),
                group.getUpdatedAt());
    }
}
