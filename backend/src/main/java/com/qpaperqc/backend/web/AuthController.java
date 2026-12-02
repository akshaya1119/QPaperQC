package com.qpaperqc.backend.web;

import com.qpaperqc.backend.infrastructure.persistence.control.entity.AuthAuditLog;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.TenantStatus;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.User;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.AuthAuditLogRepository;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.UserRepository;
import com.qpaperqc.backend.infrastructure.security.JwtService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.application.LoginOtpService;
import com.qpaperqc.backend.application.TransactionLogService;
import com.qpaperqc.backend.web.dto.ChangePasswordRequest;
import com.qpaperqc.backend.web.dto.CurrentUserResponse;
import com.qpaperqc.backend.web.dto.LoginRequest;
import com.qpaperqc.backend.web.dto.LoginResponse;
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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AuthController.class);

    private final UserRepository userRepository;
    private final AuthAuditLogRepository authAuditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TransactionLogService transactionLogService;
    private final LoginOtpService loginOtpService;

    public AuthController(UserRepository userRepository,
                           AuthAuditLogRepository authAuditLogRepository,
                           PasswordEncoder passwordEncoder,
                           JwtService jwtService,
                           TransactionLogService transactionLogService,
                           LoginOtpService loginOtpService) {
        this.userRepository = userRepository;
        this.authAuditLogRepository = authAuditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.transactionLogService = transactionLogService;
        this.loginOtpService = loginOtpService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        Optional<User> userOpt = userRepository.findByUsername(request.username());

        boolean success = userOpt.isPresent()
                && userOpt.get().isActive()
                && userOpt.get().getTenant().getStatus() == TenantStatus.ACTIVE
                && passwordEncoder.matches(request.password(), userOpt.get().getPasswordHash());

        AuthAuditLog log = new AuthAuditLog();
        log.setActivityType(success ? "LOGIN_SUCCESS" : "LOGIN_FAILED");
        log.setIpAddress(httpRequest.getRemoteAddr());
        userOpt.map(User::getUserId).ifPresent(log::setUserId);
        authAuditLogRepository.save(log);

        if (!success) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        User user = userOpt.get();
        if (loginOtpService.isEnabled()) {
            return sendOtp(user, httpRequest, true);
        }
        return ResponseEntity.ok(issueLogin(user));
    }

    /** Step 2 of an OTP login: the code emailed after the password check. */
    @PostMapping("/login/verify-otp")
    public ResponseEntity<?> verifyOtp(@RequestBody OtpVerifyRequest request, HttpServletRequest httpRequest) {
        Optional<User> userOpt = request.challengeId() == null ? Optional.empty()
                : loginOtpService.verify(request.challengeId(), request.code());
        boolean success = userOpt.isPresent() && userOpt.get().isActive()
                && userOpt.get().getTenant().getStatus() == TenantStatus.ACTIVE;
        audit(success ? "LOGIN_OTP_SUCCESS" : "LOGIN_OTP_FAILED", userOpt.map(User::getUserId).orElse(null), httpRequest);
        if (!success) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid or expired code"));
        }
        return ResponseEntity.ok(issueLogin(userOpt.get()));
    }

    /** Sends a fresh code for an open challenge (at most one every 30 seconds). */
    @PostMapping("/login/resend-otp")
    public ResponseEntity<?> resendOtp(@RequestBody OtpResendRequest request, HttpServletRequest httpRequest) {
        Optional<User> userOpt = request.challengeId() == null ? Optional.empty()
                : loginOtpService.userForChallenge(request.challengeId());
        if (!loginOtpService.isEnabled() || userOpt.isEmpty() || !userOpt.get().isActive()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Sign in again"));
        }
        return sendOtp(userOpt.get(), httpRequest, false);
    }

    private ResponseEntity<?> sendOtp(User user, HttpServletRequest httpRequest, boolean fromLogin) {
        try {
            LoginOtpService.Issued issued = loginOtpService.issue(user);
            if (issued.tooSoon() && fromLogin && issued.challengeId() != null) {
                return ResponseEntity.ok(new OtpChallengeResponse(true, issued.challengeId(),
                        LoginOtpService.maskEmail(user.getEmail())));
            }
            if (issued.tooSoon()) {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                        .body(Map.of("error", "Please wait 30 seconds before asking for another code"));
            }
            audit("LOGIN_OTP_SENT", user.getUserId(), httpRequest);
            return ResponseEntity.ok(new OtpChallengeResponse(true, issued.challengeId(),
                    LoginOtpService.maskEmail(user.getEmail())));
        } catch (Exception e) {
            LOG.error("Could not send login code to user {}", user.getUserId(), e);
            audit("LOGIN_OTP_SEND_FAILED", user.getUserId(), httpRequest);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(Map.of("error", "Could not send the login code. Please try again or contact your administrator."));
        }
    }

    private LoginResponse issueLogin(User user) {
        String token = jwtService.generateToken(
                user.getUserId(), user.getTenant().getTenantId(), user.getRole().name(), user.getUsername());
        return new LoginResponse(token, user.getRole().name(), user.getTenant().getTenantId(), user.getUserId());
    }

    private void audit(String type, UUID userId, HttpServletRequest httpRequest) {
        AuthAuditLog entry = new AuthAuditLog();
        entry.setActivityType(type);
        entry.setIpAddress(httpRequest.getRemoteAddr());
        if (userId != null) {
            entry.setUserId(userId);
        }
        authAuditLogRepository.save(entry);
    }

    public record OtpVerifyRequest(UUID challengeId, String code) {}

    public record OtpResendRequest(UUID challengeId) {}

    public record OtpChallengeResponse(boolean otpRequired, UUID challengeId, String maskedEmail) {}

    /**
     * Sliding session: re-issues a fresh token to a caller whose current token is still valid, so
     * an actively used session isn't cut off at the fixed jwt.expiration-minutes mark (the app's
     * 15-minute idle sign-out is what ends an unattended session, not token age). Re-checks the
     * user and tenant are still active — a deactivated account stops being able to renew at once.
     */
    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(Authentication authentication) {
        Optional<User> userOpt = userRepository.findByUsername(authentication.getName());
        if (userOpt.isEmpty() || !userOpt.get().isActive()
                || userOpt.get().getTenant().getStatus() != TenantStatus.ACTIVE) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        User user = userOpt.get();
        String token = jwtService.generateToken(
                user.getUserId(), user.getTenant().getTenantId(), user.getRole().name(), user.getUsername());
        LOG.info("Login renewed for '{}'", user.getUsername());
        return ResponseEntity.ok(new LoginResponse(token, user.getRole().name(), user.getTenant().getTenantId(), user.getUserId()));
    }

    @GetMapping("/me")
    public ResponseEntity<CurrentUserResponse> me(Authentication authentication) {
        String role = authentication.getAuthorities().stream()
                .findFirst()
                .map(Object::toString)
                .map(a -> a.replaceFirst("^ROLE_", ""))
                .orElse(null);

        return ResponseEntity.ok(new CurrentUserResponse(authentication.getName(), TenantContext.get(), role));
    }

    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(@RequestBody ChangePasswordRequest request,
                                             Authentication authentication,
                                             HttpServletRequest httpRequest) {
        User user = userRepository.findByUsername(authentication.getName()).orElseThrow();

        if (request.newPassword() == null || request.newPassword().length() < 8) {
            return ResponseEntity.badRequest().body(Map.of("error", "New password must be at least 8 characters"));
        }

        boolean matches = passwordEncoder.matches(request.currentPassword(), user.getPasswordHash());

        AuthAuditLog log = new AuthAuditLog();
        log.setActivityType(matches ? "PASSWORD_CHANGE_SUCCESS" : "PASSWORD_CHANGE_FAILED");
        log.setIpAddress(httpRequest.getRemoteAddr());
        log.setUserId(user.getUserId());
        authAuditLogRepository.save(log);

        if (!matches) {
            return ResponseEntity.badRequest().body(Map.of("error", "Current password is incorrect"));
        }

        Map<String, Object> before = userSnapshot(user);
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);

        Map<String, Object> after = userSnapshot(user);
        after.put("passwordChanged", true);
        transactionLogService.record("User", user.getUserId(), "EDIT", before, after, user.getUsername());

        return ResponseEntity.ok().build();
    }

    private Map<String, Object> userSnapshot(User user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("username", user.getUsername());
        map.put("email", user.getEmail());
        map.put("role", user.getRole().name());
        map.put("active", user.isActive());
        return map;
    }
}
