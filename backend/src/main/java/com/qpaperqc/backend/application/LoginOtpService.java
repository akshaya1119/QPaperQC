package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.notification.EmailService;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.LoginOtpCode;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.User;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.LoginOtpCodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Email one-time code as a second login step. Off unless {@code app.auth.email-otp.enabled} is
 * true, so an instance that doesn't turn it on logs in exactly as before. Codes are 6 digits,
 * stored hashed, valid 10 minutes, single-use, and locked after 5 wrong tries; a new code
 * invalidates the previous ones and cannot be requested more than once every 30 seconds.
 */
@Service
public class LoginOtpService {

    private static final Logger log = LoggerFactory.getLogger(LoginOtpService.class);
    private static final int CODE_LENGTH = 6;
    private static final long VALID_MINUTES = 10;
    private static final int MAX_ATTEMPTS = 5;
    private static final long RESEND_COOLDOWN_SECONDS = 30;

    private final boolean enabled;
    private final LoginOtpCodeRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final SecureRandom secureRandom = new SecureRandom();

    public LoginOtpService(@Value("${app.auth.email-otp.enabled:false}") boolean enabled,
                           LoginOtpCodeRepository repository,
                           PasswordEncoder passwordEncoder,
                           EmailService emailService) {
        this.enabled = enabled;
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Result of issuing a code: the challenge id the client must send back, or why it failed. */
    public record Issued(UUID challengeId, boolean tooSoon) {}

    /** Creates and emails a new code. Throws if the email cannot be sent. */
    @Transactional("controlTransactionManager")
    public Issued issue(User user) {
        var open = repository.findByUser_UserIdAndUsedFalse(user.getUserId());
        OffsetDateTime now = OffsetDateTime.now();
        boolean tooSoon = open.stream().anyMatch(c -> c.getCreatedAt() != null
                && c.getCreatedAt().isAfter(now.minusSeconds(RESEND_COOLDOWN_SECONDS)));
        if (tooSoon) {
            // A code went out moments ago and is still valid: hand back its challenge so a
            // second sign-in click can carry on to the code screen instead of dead-ending.
            UUID existing = open.stream()
                    .filter(c -> c.getCreatedAt() != null)
                    .max(java.util.Comparator.comparing(LoginOtpCode::getCreatedAt))
                    .map(LoginOtpCode::getOtpId).orElse(null);
            return new Issued(existing, true);
        }
        open.forEach(c -> c.setUsed(true));
        repository.saveAll(open);

        String code = String.format("%0" + CODE_LENGTH + "d", secureRandom.nextInt((int) Math.pow(10, CODE_LENGTH)));
        LoginOtpCode otp = new LoginOtpCode();
        otp.setUser(user);
        otp.setCodeHash(passwordEncoder.encode(code));
        otp.setExpiresAt(now.plusMinutes(VALID_MINUTES));
        otp = repository.save(otp);

        emailService.send(user.getEmail(), "QPaperQC login code",
                "Your QPaperQC login code is " + code + ". It expires in " + VALID_MINUTES
                        + " minutes. If you did not try to sign in, ignore this email and tell your administrator.");
        return new Issued(otp.getOtpId(), false);
    }

    /** The user a challenge was issued to, if it is still open — used to resend. */
    public Optional<User> userForChallenge(UUID challengeId) {
        return repository.findById(challengeId)
                .filter(c -> !c.isUsed())
                .map(LoginOtpCode::getUser);
    }

    /** Checks a code; on success consumes it and returns the user. Wrong tries are counted. */
    @Transactional("controlTransactionManager")
    public Optional<User> verify(UUID challengeId, String code) {
        Optional<LoginOtpCode> found = repository.findById(challengeId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        LoginOtpCode otp = found.get();
        if (otp.isUsed() || otp.getExpiresAt().isBefore(OffsetDateTime.now()) || otp.getAttempts() >= MAX_ATTEMPTS) {
            return Optional.empty();
        }
        if (code == null || !passwordEncoder.matches(code.trim(), otp.getCodeHash())) {
            otp.setAttempts(otp.getAttempts() + 1);
            if (otp.getAttempts() >= MAX_ATTEMPTS) {
                otp.setUsed(true);
                log.warn("Login code locked after {} wrong tries for user {}", MAX_ATTEMPTS, otp.getUser().getUserId());
            }
            repository.save(otp);
            return Optional.empty();
        }
        otp.setUsed(true);
        repository.save(otp);
        return Optional.of(otp.getUser());
    }

    public static String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "your registered email";
        }
        int at = email.indexOf('@');
        String local = email.substring(0, at);
        return (local.isEmpty() ? "" : local.charAt(0)) + "***" + email.substring(at);
    }
}
