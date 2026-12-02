package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.TenantProvisioningService;
import com.qpaperqc.backend.application.UserManagementService;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.Tenant;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.User;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.TenantRepository;
import com.qpaperqc.backend.web.dto.CreateTenantAdministratorRequest;
import com.qpaperqc.backend.web.dto.CreateTenantRequest;
import com.qpaperqc.backend.web.dto.CreateUserRequest;
import com.qpaperqc.backend.web.dto.TenantResponse;
import com.qpaperqc.backend.web.dto.UpdateTenantRequest;
import com.qpaperqc.backend.web.dto.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/platform/tenants")
public class PlatformTenantController {

    private final TenantProvisioningService provisioningService;
    private final TenantRepository tenantRepository;
    private final UserManagementService userManagementService;

    public PlatformTenantController(TenantProvisioningService provisioningService, TenantRepository tenantRepository,
                                     UserManagementService userManagementService) {
        this.provisioningService = provisioningService;
        this.tenantRepository = tenantRepository;
        this.userManagementService = userManagementService;
    }

    @PostMapping
    public ResponseEntity<TenantResponse> create(@Valid @RequestBody CreateTenantRequest request) {
        Tenant tenant = provisioningService.provision(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(tenant));
    }

    @GetMapping
    public ResponseEntity<List<TenantResponse>> list() {
        return ResponseEntity.ok(tenantRepository.findAll().stream().map(this::toResponse).toList());
    }

    @PutMapping("/{id}")
    public ResponseEntity<TenantResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateTenantRequest request) {
        Tenant updated = provisioningService.update(id, request);
        return ResponseEntity.ok(toResponse(updated));
    }

    @PostMapping("/{id}/administrators")
    public ResponseEntity<UserResponse> createAdministrator(@PathVariable UUID id,
                                                              @Valid @RequestBody CreateTenantAdministratorRequest request,
                                                              Authentication authentication) {
        User created = userManagementService.create(id,
                new CreateUserRequest(request.username(), request.email(), request.password(), "ADMINISTRATOR"),
                authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleFailure(Exception ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(
                user.getUserId(), user.getUsername(), user.getEmail(), user.getRole().name(), user.isActive(), user.getCreatedAt());
    }

    private TenantResponse toResponse(Tenant tenant) {
        return new TenantResponse(
                tenant.getTenantId(),
                tenant.getTenantName(),
                tenant.getDbHost(),
                tenant.getDbPort(),
                tenant.getDbName(),
                tenant.getDbUsername(),
                tenant.getStartDate(),
                tenant.getEndDate(),
                tenant.getStatus().name(),
                tenant.getCreatedAt());
    }
}
