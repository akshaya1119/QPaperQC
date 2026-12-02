package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.AuthAuditLog;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.Tenant;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.User;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.UserRole;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.AuthAuditLogRepository;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.TenantRepository;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.UserRepository;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.CreateUserRequest;
import com.qpaperqc.backend.web.dto.UpdateUserRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class UserManagementService {

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final AuthAuditLogRepository authAuditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final TransactionLogService transactionLogService;
    private final String defaultPassword;

    @PersistenceContext(unitName = "control")
    private EntityManager entityManager;

    public UserManagementService(UserRepository userRepository,
                                  TenantRepository tenantRepository,
                                  AuthAuditLogRepository authAuditLogRepository,
                                  PasswordEncoder passwordEncoder,
                                  TransactionLogService transactionLogService,
                                  @Value("${app.security.default-password}") String defaultPassword) {
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.authAuditLogRepository = authAuditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.transactionLogService = transactionLogService;
        this.defaultPassword = defaultPassword;
    }

    @Transactional("controlTransactionManager")
    public List<User> list(UUID tenantId) {
        return userRepository.findAllByTenant_TenantId(tenantId);
    }

    @Transactional("controlTransactionManager")
    public User create(UUID tenantId, CreateUserRequest request, String actorUsername) {
        userRepository.findByUsername(request.username()).ifPresent(existing -> {
            throw new IllegalArgumentException("Username already in use: " + request.username());
        });

        Tenant tenant = tenantRepository.findById(tenantId).orElseThrow();

        User user = new User();
        user.setTenant(tenant);
        user.setUsername(request.username());
        user.setEmail(request.email());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(UserRole.valueOf(request.role()));
        user.setActive(true);

        // created_at is DB-generated (not insertable). UUID ids don't require a DB round-trip
        // to assign, so save() alone doesn't flush the INSERT — saveAndFlush() first, then
        // refresh() to pull the DB-computed created_at back into the managed instance.
        User saved = userRepository.saveAndFlush(user);
        entityManager.refresh(saved);

        // TenantContext may be unset here (e.g. a platform-admin bootstrapping the first
        // administrator for a tenant carries no tenant_id claim), so it's set explicitly from
        // the tenantId parameter rather than relied on ambiently.
        TenantContext.set(tenantId);
        transactionLogService.record("User", saved.getUserId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional("controlTransactionManager")
    public User update(UUID tenantId, UUID userId, UpdateUserRequest request, String actorUsername) {
        User user = requireOwnedByTenant(tenantId, userId);

        userRepository.findByUsername(request.username())
                .filter(other -> !other.getUserId().equals(userId))
                .ifPresent(other -> {
                    throw new IllegalArgumentException("Username already in use: " + request.username());
                });

        Map<String, Object> before = snapshot(user);

        user.setUsername(request.username());
        user.setEmail(request.email());
        user.setRole(UserRole.valueOf(request.role()));
        user.setActive(request.active());

        User saved = userRepository.save(user);

        TenantContext.set(tenantId);
        transactionLogService.record("User", saved.getUserId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional("controlTransactionManager")
    public String resetPasswordToDefault(UUID tenantId, UUID userId, String actingAdminUsername, String ipAddress) {
        User user = requireOwnedByTenant(tenantId, userId);
        Map<String, Object> before = snapshot(user);

        user.setPasswordHash(passwordEncoder.encode(defaultPassword));
        userRepository.save(user);

        User actingAdmin = userRepository.findByUsername(actingAdminUsername).orElse(null);

        AuthAuditLog log = new AuthAuditLog();
        log.setActivityType("PASSWORD_RESET_BY_ADMIN");
        log.setIpAddress(ipAddress);
        log.setUserId(user.getUserId());
        if (actingAdmin != null) {
            log.setPerformedByUserId(actingAdmin.getUserId());
        }
        authAuditLogRepository.save(log);

        Map<String, Object> after = snapshot(user);
        after.put("passwordReset", true);
        TenantContext.set(tenantId);
        transactionLogService.record("User", user.getUserId(), "EDIT", before, after, actingAdminUsername);

        return defaultPassword;
    }

    private Map<String, Object> snapshot(User user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("username", user.getUsername());
        map.put("email", user.getEmail());
        map.put("role", user.getRole().name());
        map.put("active", user.isActive());
        return map;
    }

    private User requireOwnedByTenant(UUID tenantId, UUID userId) {
        return userRepository.findByUserIdAndTenant_TenantId(userId, tenantId)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));
    }
}
