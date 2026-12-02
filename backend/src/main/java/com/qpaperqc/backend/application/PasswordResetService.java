package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.notification.EmailService;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.AuthAuditLog;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.PasswordResetCode;
import com.qpaperqc.backend.infrastructure.persistence.control.entity.User;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.AuthAuditLogRepository;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.PasswordResetCodeRepository;
import com.qpaperqc.backend.infrastructure.persistence.control.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Optional;

@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final int CODE_LENGTH = 6;
    private static final long CODE_VALID_MINUTES = 15;

    private final UserRepository userRepository;
    private final PasswordResetCodeRepository resetCodeRepository;
    private final AuthAuditLogRepository authAuditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final SecureRandom secureRandom = new SecureRandom();

    public PasswordResetService(UserRepository userRepository,
                                 PasswordResetCodeRepository resetCodeRepository,
                                 AuthAuditLogRepository authAuditLogRepository,
                                 PasswordEncoder passwordEncoder,
                                 EmailService emailService) {
        this.userRepository = userRepository;
        this.resetCodeRepository = resetCodeRepository;
        this.authAuditLogRepository = authAuditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
    }

    @Transactional("controlTransactionManager")
    public void requestReset(String username, String ipAddress) {
        Optional<User> userOpt = userRepository.findByUsername(username);

        userOpt.ifPresent(user -> {
            String code = generateCode();

            PasswordResetCode resetCode = new PasswordResetCode();
            resetCode.setUser(user);
            resetCode.setCodeHash(passwordEncoder.encode(code));
            resetCode.setExpiresAt(OffsetDateTime.now().plusMinutes(CODE_VALID_MINUTES));
            resetCode.setUsed(false);
            resetCodeRepository.save(resetCode);

            // Email delivery failures must never change this endpoint's response — otherwise
            // a valid-username request (which reaches this branch) becomes distinguishable
            // from an invalid one purely by whether sending happened to succeed.
            try {
                emailService.send(user.getEmail(), "QPaperQC password reset code",
                        "Your password reset code is " + code + ". It expires in " + CODE_VALID_MINUTES + " minutes.");
            } catch (Exception e) {
                log.error("Failed to send password reset email to user {}", user.getUserId(), e);
            }
        });

        logAttempt("PASSWORD_RESET_REQUESTED", userOpt.orElse(null), ipAddress);
    }

    public boolean verifyCode(String username, String code) {
        return userRepository.findByUsername(username)
                .flatMap(user -> resetCodeRepository.findTopByUser_UserIdAndUsedFalseOrderByCreatedAtDesc(user.getUserId()))
                .filter(resetCode -> resetCode.getExpiresAt().isAfter(OffsetDateTime.now()))
                .filter(resetCode -> passwordEncoder.matches(code, resetCode.getCodeHash()))
                .isPresent();
    }

    @Transactional("controlTransactionManager")
    public boolean confirmReset(String username, String code, String newPassword, String ipAddress) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        boolean success = false;

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            Optional<PasswordResetCode> resetOpt = resetCodeRepository
                    .findTopByUser_UserIdAndUsedFalseOrderByCreatedAtDesc(user.getUserId())
                    .filter(resetCode -> resetCode.getExpiresAt().isAfter(OffsetDateTime.now()))
                    .filter(resetCode -> passwordEncoder.matches(code, resetCode.getCodeHash()));

            if (resetOpt.isPresent()) {
                user.setPasswordHash(passwordEncoder.encode(newPassword));
                userRepository.save(user);

                PasswordResetCode resetCode = resetOpt.get();
                resetCode.setUsed(true);
                resetCodeRepository.save(resetCode);

                success = true;
            }
        }

        logAttempt(success ? "PASSWORD_RESET_SUCCESS" : "PASSWORD_RESET_FAILED", userOpt.orElse(null), ipAddress);
        return success;
    }

    private void logAttempt(String activityType, User user, String ipAddress) {
        AuthAuditLog log = new AuthAuditLog();
        log.setActivityType(activityType);
        log.setIpAddress(ipAddress);
        if (user != null) {
            log.setUserId(user.getUserId());
        }
        authAuditLogRepository.save(log);
    }

    private String generateCode() {
        int max = (int) Math.pow(10, CODE_LENGTH);
        int value = secureRandom.nextInt(max);
        return String.format("%0" + CODE_LENGTH + "d", value);
    }
}
