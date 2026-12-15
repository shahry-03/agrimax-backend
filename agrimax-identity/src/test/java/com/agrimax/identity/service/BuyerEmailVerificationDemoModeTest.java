package com.agrimax.identity.service;

import com.agrimax.identity.config.IdentityProperties;
import com.agrimax.identity.dto.BuyerRegisterRequest;
import com.agrimax.identity.dto.UserResponse;
import com.agrimax.identity.entity.Role;
import com.agrimax.identity.entity.User;
import com.agrimax.identity.entity.VerificationToken;
import com.agrimax.identity.repository.RoleRepository;
import com.agrimax.identity.repository.UserRepository;
import com.agrimax.identity.service.impl.BuyerAuthServiceImpl;
import com.agrimax.identity.service.impl.EmailServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BuyerEmailVerificationDemoModeTest {

    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private JwtService jwtService;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private VerificationTokenService verificationTokenService;
    @Mock private AccountLockoutService accountLockoutService;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private JavaMailSender mailSender;

    @Test
    void smtpConfigDetectsPlaceholderVsRealCredentials() {
        IdentityProperties props = new IdentityProperties();

        EmailServiceImpl placeholderEmailService = new EmailServiceImpl(
                mailSender,
                props,
                "sandbox.smtp.mailtrap.io",
                "your-mailtrap-username",
                "your-mailtrap-password"
        );
        assertFalse(placeholderEmailService.isSmtpConfigured());

        EmailServiceImpl realEmailService = new EmailServiceImpl(
                mailSender,
                props,
                "smtp.gmail.com",
                "founder@gmail.com",
                "abcdabcdabcdabcd"
        );
        assertTrue(realEmailService.isSmtpConfigured());
    }

    @Test
    void registerIncludesDemoVerificationWhenDemoModeEnabledAndOmitsWhenDisabled() {
        Role buyerRole = Role.builder().id(UUID.randomUUID()).roleName("BUYER").build();
        when(userRepository.existsByEmail("buyer@example.com")).thenReturn(false);
        when(roleRepository.findByRoleName("BUYER")).thenReturn(Optional.of(buyerRole));
        when(passwordEncoder.encode(any())).thenReturn("encoded");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });

        VerificationToken vt = VerificationToken.builder()
                .token("verif-token-123")
                .type(VerificationToken.TokenType.EMAIL_VERIFICATION)
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();
        when(verificationTokenService.createEmailVerificationToken(any(User.class))).thenReturn(vt);

        IdentityProperties demoProps = new IdentityProperties();
        demoProps.getEmail().setDemoMode(true);
        demoProps.getEmail().setFrontendBaseUrl("https://agrimax-frontend.vercel.app/");
        EmailServiceImpl emailService = new EmailServiceImpl(mailSender, demoProps);

        BuyerAuthServiceImpl demoService = new BuyerAuthServiceImpl(
                userRepository, roleRepository, passwordEncoder, authenticationManager,
                jwtService, refreshTokenService, verificationTokenService,
                emailService, accountLockoutService, eventPublisher, demoProps
        );

        UserResponse demoResp = demoService.register(new BuyerRegisterRequest("buyer@example.com", "Test@1234", "Ali"));
        assertEquals("verif-token-123", demoResp.demoVerificationToken());
        assertEquals("https://agrimax-frontend.vercel.app/verify-email?token=verif-token-123", demoResp.demoVerificationUrl());

        IdentityProperties prodProps = new IdentityProperties();
        prodProps.getEmail().setDemoMode(false);
        EmailServiceImpl prodEmailService = new EmailServiceImpl(mailSender, prodProps);

        BuyerAuthServiceImpl prodService = new BuyerAuthServiceImpl(
                userRepository, roleRepository, passwordEncoder, authenticationManager,
                jwtService, refreshTokenService, verificationTokenService,
                prodEmailService, accountLockoutService, eventPublisher, prodProps
        );

        UserResponse prodResp = prodService.register(new BuyerRegisterRequest("buyer@example.com", "Test@1234", "Ali"));
        assertNull(prodResp.demoVerificationToken());
        assertNull(prodResp.demoVerificationUrl());
    }

    @Test
    void resendVerificationReturnsDemoTokenOnlyForUnverifiedUsersInDemoMode() {
        User unverified = User.builder()
                .id(UUID.randomUUID())
                .email("unverified@example.com")
                .name("Buyer")
                .emailVerified(false)
                .build();
        User verified = User.builder()
                .id(UUID.randomUUID())
                .email("verified@example.com")
                .name("Buyer")
                .emailVerified(true)
                .build();

        VerificationToken vt = VerificationToken.builder()
                .token("resend-token-456")
                .type(VerificationToken.TokenType.EMAIL_VERIFICATION)
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        when(userRepository.findByEmail("unverified@example.com")).thenReturn(Optional.of(unverified));
        when(userRepository.findByEmail("verified@example.com")).thenReturn(Optional.of(verified));
        when(verificationTokenService.createEmailVerificationToken(unverified)).thenReturn(vt);

        IdentityProperties demoProps = new IdentityProperties();
        demoProps.getEmail().setDemoMode(true);
        demoProps.getEmail().setFrontendBaseUrl("https://agrimax-frontend.vercel.app");
        EmailServiceImpl emailService = new EmailServiceImpl(mailSender, demoProps);

        BuyerAuthServiceImpl demoService = new BuyerAuthServiceImpl(
                userRepository, roleRepository, passwordEncoder, authenticationManager,
                jwtService, refreshTokenService, verificationTokenService,
                emailService, accountLockoutService, eventPublisher, demoProps
        );

        Map<String, String> unverifiedMap = demoService.resendVerificationEmail("unverified@example.com");
        assertNotNull(unverifiedMap);
        assertEquals("resend-token-456", unverifiedMap.get("demoVerificationToken"));
        assertEquals("https://agrimax-frontend.vercel.app/verify-email?token=resend-token-456", unverifiedMap.get("demoVerificationUrl"));

        assertNull(demoService.resendVerificationEmail("verified@example.com"));

        demoProps.getEmail().setDemoMode(false);
        assertNull(demoService.resendVerificationEmail("unverified@example.com"));
    }
}
