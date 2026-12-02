package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.UserManagementService;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.User;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.CreateUserRequest;
import com.qpaperqc.backend.web.dto.ResetPasswordResponse;
import com.qpaperqc.backend.web.dto.UpdateUserRequest;
import com.qpaperqc.backend.web.dto.UserResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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
@RequestMapping("/api/v1/tenant/users")
public class UserMasterController {

    private final UserManagementService userManagementService;

    public UserMasterController(UserManagementService userManagementService) {
        this.userManagementService = userManagementService;
    }

    @GetMapping
    public List<UserResponse> list() {
        return userManagementService.list(TenantContext.get()).stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request, Authentication authentication) {
        User created = userManagementService.create(TenantContext.get(), request, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<UserResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request,
                                                Authentication authentication) {
        User updated = userManagementService.update(TenantContext.get(), id, request, authentication.getName());
        return ResponseEntity.ok(toResponse(updated));
    }

    @PostMapping("/{id}/reset-password")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ResetPasswordResponse> resetPassword(
            @PathVariable UUID id, Authentication authentication, HttpServletRequest httpRequest) {
        String defaultPassword = userManagementService.resetPasswordToDefault(
                TenantContext.get(), id, authentication.getName(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok(new ResetPasswordResponse(defaultPassword));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(
                user.getUserId(), user.getUsername(), user.getEmail(), user.getRole().name(), user.isActive(), user.getCreatedAt());
    }
}
