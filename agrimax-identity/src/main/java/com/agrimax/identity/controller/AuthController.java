package com.agrimax.identity.controller;

import com.agrimax.common.dto.ApiResponse;
import com.agrimax.common.ratelimit.RateLimit;
import com.agrimax.identity.dto.AuthResponse;
import com.agrimax.identity.dto.SendOtpRequest;
import com.agrimax.identity.dto.VerifyOtpRequest;
import com.agrimax.identity.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Value("${agrimax.identity.otp.demo-mode:false}")
    private boolean otpDemoMode;

    @PostMapping({"/send-otp", "/farmer/send-otp"})
    @RateLimit(name = "farmer-send-otp", capacity = 5, refillTokens = 5,
               refillPeriod = 15, refillUnit = RateLimit.RefillUnit.MINUTES)
    public ResponseEntity<ApiResponse<Map<String, Object>>> sendOtp(@Valid @RequestBody SendOtpRequest request) {
        String otpCode = authService.sendOtp(request);
        if (otpDemoMode) {
            return ResponseEntity.ok(
                    ApiResponse.success(
                            Map.of("demoMode", true, "demoOtp", otpCode),
                            "Demo OTP generated",
                            "ڈیمو OTP کوڈ تیار ہے")
            );
        }
        return ResponseEntity.ok(
                ApiResponse.success(null, "OTP has been sent to your phone", "OTP آپ کے فون پر بھیج دیا گیا ہے")
        );
    }

    @PostMapping({"/verify-otp", "/farmer/verify-otp"})
    @RateLimit(name = "farmer-verify-otp", capacity = 10, refillTokens = 10,
               refillPeriod = 15, refillUnit = RateLimit.RefillUnit.MINUTES)
    public ResponseEntity<ApiResponse<AuthResponse>> verifyOtp(@Valid @RequestBody VerifyOtpRequest request) {
        AuthResponse response = authService.verifyOtp(request);
        return ResponseEntity.ok(
                ApiResponse.success(response, "Login successful", "لاگ ان کامیاب")
        );
    }
}
