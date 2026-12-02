package com.qpaperqc.backend.infrastructure.notification;

public interface EmailService {

    void send(String to, String subject, String body);
}
