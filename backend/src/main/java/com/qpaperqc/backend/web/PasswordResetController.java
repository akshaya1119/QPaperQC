package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.PasswordResetService;
import com.qpaperqc.backend.web.dto.ConfirmResetRequest;
import com.qpaperqc.backend.web.dto.ForgotPasswordRequest;
import com.qpaperqc.backend.web.dto.VerifyResetCodeRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class PasswordResetController {

    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Void> forgotPassword(@RequestBody ForgotPasswordRequest request, HttpServletRequest httpRequest) {
        passwordResetService.requestReset(request.username(), httpRequest.getRemoteAddr());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/reset-password/verify")
    public ResponseEntity<Void> verifyResetCode(@RequestBody VerifyResetCodeRequest request) {
        boolean valid = passwordResetService.verifyCode(request.username(), request.code());
        return valid ? ResponseEntity.ok().build() : ResponseEntity.badRequest().build();
    }

    @PostMapping("/reset-password/confirm")
    public ResponseEntity<Void> confirmReset(@RequestBody ConfirmResetRequest request, HttpServletRequest httpRequest) {
        if (!request.newPassword().equals(request.confirmPassword())) {
            return ResponseEntity.badRequest().build();
        }

        boolean success = passwordResetService.confirmReset(
                request.username(), request.code(), request.newPassword(), httpRequest.getRemoteAddr());

        return success ? ResponseEntity.ok().build() : ResponseEntity.badRequest().build();
    }
}
