package com.agrimax.identity.service;

import com.agrimax.identity.dto.*;

import java.util.Map;

public interface BuyerAuthService {

    UserResponse register(BuyerRegisterRequest request);

    TokenResponse login(BuyerLoginRequest request, String ipAddress, String userAgent);

    void verifyEmail(String token);

    Map<String, String> resendVerificationEmail(String email);

    Map<String, String> forgotPassword(String email);

    void resetPassword(ResetPasswordRequest request);
}
