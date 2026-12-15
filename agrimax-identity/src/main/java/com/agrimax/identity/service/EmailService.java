package com.agrimax.identity.service;

public interface EmailService {

    void sendVerificationEmail(String toEmail, String userName, String verificationToken);
    void sendPasswordResetEmail(String toEmail, String userName, String resetToken);
    void sendWelcomeEmail(String toEmail, String userName);
    void sendPasswordChangedEmail(String toEmail, String userName);
    void sendAccountLockedEmail(String toEmail, String userName, int maxAttempts, int lockDurationMinutes);
    void sendAccountUnlockedEmail(String toEmail, String userName);

    default boolean isSmtpConfigured() {
        return true;
    }

    default String buildVerificationUrl(String verificationToken) {
        return "/verify-email?token=" + verificationToken;
    }

    default String buildPasswordResetUrl(String resetToken) {
        return "/reset-password?token=" + resetToken;
    }
}
