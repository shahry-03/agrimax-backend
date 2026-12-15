package com.agrimax.identity.dto;

import com.agrimax.identity.entity.User;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserResponse(
        UUID id,
        String email,
        String phoneNumber,
        String name,
        String role,
        String preferredMode,
        String languagePref,
        boolean emailVerified,
        boolean enabled,
        boolean twoFactorEnabled,
        String demoVerificationToken,
        String demoVerificationUrl
) {
    public UserResponse(
            UUID id,
            String email,
            String phoneNumber,
            String name,
            String role,
            String preferredMode,
            String languagePref,
            boolean emailVerified,
            boolean enabled,
            boolean twoFactorEnabled
    ) {
        this(id, email, phoneNumber, name, role, preferredMode, languagePref,
                emailVerified, enabled, twoFactorEnabled, null, null);
    }

    public static UserResponse from(User u) {
        return fromWithDemoVerification(u, null, null);
    }

    public static UserResponse fromWithDemoVerification(
            User u,
            String demoVerificationToken,
            String demoVerificationUrl) {
        return new UserResponse(
                u.getId(), u.getEmail(), u.getPhoneNumber(), u.getName(), u.getRole(),
                u.getPreferredMode() != null ? u.getPreferredMode().name() : null,
                u.getLanguagePref(), u.isEmailVerified(), u.isEnabled(), u.isTwoFactorEnabled(),
                demoVerificationToken, demoVerificationUrl);
    }
}
