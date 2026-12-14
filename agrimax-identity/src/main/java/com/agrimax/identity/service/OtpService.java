package com.agrimax.identity.service;

import com.agrimax.identity.entity.OtpToken;
import com.agrimax.identity.entity.User;
import com.agrimax.identity.repository.OtpTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Service
@RequiredArgsConstructor
public class OtpService {

    private static final int MAX_FAILED_ATTEMPTS = 3;
    private static final int MAX_TRACKED_PHONES = 10_000;
    private static final Duration ATTEMPT_TTL = Duration.ofHours(1);

    private static final class AttemptEntry {
        final AtomicInteger count = new AtomicInteger(0);
        volatile Instant updatedAt = Instant.now();
    }

    private final OtpTokenRepository otpTokenRepository;
    private final SecureRandom random = new SecureRandom();

    /** Bounded in-memory failed attempt counter per phone. */
    private final Map<String, AttemptEntry> failedAttempts = new ConcurrentHashMap<>();

    @Transactional
    public OtpToken generateAndSendOtp(User user) {
        String otpCode = String.format("%06d", random.nextInt(1_000_000));

        OtpToken otpToken = OtpToken.builder()
                .user(user)
                .otpCode(otpCode)
                .expiresAt(Instant.now().plus(5, ChronoUnit.MINUTES))
                .verified(false)
                .build();

        otpToken = otpTokenRepository.save(otpToken);

        // Reset failed attempts on new OTP
        failedAttempts.remove(user.getPhoneNumber());

        log.info("═══════════════════════════════════════");
        log.info("  📱 OTP for {}: {}", user.getPhoneNumber(), otpCode);
        log.info("═══════════════════════════════════════");

        return otpToken;
    }

    @Transactional
    public boolean verifyOtp(String phoneNumber, String otpCode) {
        if (failedAttempts.size() >= MAX_TRACKED_PHONES && !failedAttempts.containsKey(phoneNumber)) {
            cleanupExpiredAttempts();
        }
        // 🔒 Brute-force guard
        AttemptEntry entry = failedAttempts.computeIfAbsent(phoneNumber, k -> new AttemptEntry());

        if (entry.count.get() >= MAX_FAILED_ATTEMPTS) {
            entry.updatedAt = Instant.now();
            log.warn("🚫 OTP brute-force blocked for phone: {} ({} failures)",
                    phoneNumber, entry.count.get());
            return false;
        }

        boolean valid = otpTokenRepository
                .findTopByUser_PhoneNumberAndVerifiedFalseOrderByCreatedAtDesc(phoneNumber)
                .filter(token -> token.getExpiresAt().isAfter(Instant.now()))
                .filter(token -> token.getOtpCode().equals(otpCode))
                .map(token -> {
                    token.setVerified(true);
                    otpTokenRepository.save(token);
                    return true;
                })
                .orElse(false);

        if (valid) {
            failedAttempts.remove(phoneNumber);   // reset on success
        } else {
            int count = entry.count.incrementAndGet();
            entry.updatedAt = Instant.now();
            log.warn("❌ Failed OTP attempt #{} for phone: {}", count, phoneNumber);
        }

        return valid;
    }

    @Scheduled(fixedRate = 900_000)
    public void cleanupExpiredAttempts() {
        Instant cutoff = Instant.now().minus(ATTEMPT_TTL);
        failedAttempts.entrySet().removeIf(e -> e.getValue().updatedAt.isBefore(cutoff));
        if (failedAttempts.size() >= MAX_TRACKED_PHONES) {
            int toDrop = Math.max(1, failedAttempts.size() / 10);
            var it = failedAttempts.keySet().iterator();
            while (it.hasNext() && toDrop-- > 0) {
                it.next();
                it.remove();
            }
        }
    }
}