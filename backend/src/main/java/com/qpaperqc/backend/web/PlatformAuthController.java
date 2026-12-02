package com.qpaperqc.backend.web;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.AuthAuditLog;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.PlatformAdmin;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.AuthAuditLogRepository;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.PlatformAdminRepository;
import com.qpaperqc.backend.infrastructure.security.JwtService;
import com.qpaperqc.backend.web.dto.CurrentPlatformAdminResponse;
import com.qpaperqc.backend.web.dto.PlatformLoginRequest;
import com.qpaperqc.backend.web.dto.PlatformLoginResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

@RestController
@RequestMapping("/api/v1/platform-auth")
public class PlatformAuthController {

    private final PlatformAdminRepository platformAdminRepository;
    private final AuthAuditLogRepository authAuditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public PlatformAuthController(PlatformAdminRepository platformAdminRepository,
                                   AuthAuditLogRepository authAuditLogRepository,
                                   PasswordEncoder passwordEncoder,
                                   JwtService jwtService) {
        this.platformAdminRepository = platformAdminRepository;
        this.authAuditLogRepository = authAuditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    public ResponseEntity<PlatformLoginResponse> login(@RequestBody PlatformLoginRequest request, HttpServletRequest httpRequest) {
        Optional<PlatformAdmin> adminOpt = platformAdminRepository.findByUsername(request.username());

        boolean success = adminOpt.isPresent()
                && adminOpt.get().isActive()
                && passwordEncoder.matches(request.password(), adminOpt.get().getPasswordHash());

        AuthAuditLog log = new AuthAuditLog();
        log.setActivityType(success ? "PLATFORM_LOGIN_SUCCESS" : "PLATFORM_LOGIN_FAILED");
        log.setIpAddress(httpRequest.getRemoteAddr());
        adminOpt.map(PlatformAdmin::getAdminId).ifPresent(log::setUserId);
        authAuditLogRepository.save(log);

        if (!success) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        PlatformAdmin admin = adminOpt.get();
        String token = jwtService.generatePlatformToken(admin.getAdminId(), admin.getUsername());

        return ResponseEntity.ok(new PlatformLoginResponse(token, admin.getAdminId(), admin.getUsername()));
    }

    @GetMapping("/me")
    public ResponseEntity<CurrentPlatformAdminResponse> me(Authentication authentication) {
        String role = authentication.getAuthorities().stream()
                .findFirst()
                .map(Object::toString)
                .map(a -> a.replaceFirst("^ROLE_", ""))
                .orElse(null);

        return ResponseEntity.ok(new CurrentPlatformAdminResponse(authentication.getName(), role));
    }
}
