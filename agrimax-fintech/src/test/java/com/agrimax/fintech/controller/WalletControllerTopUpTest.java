package com.agrimax.fintech.controller;

import com.agrimax.common.dto.ApiResponse;
import com.agrimax.common.exception.BadRequestException;
import com.agrimax.fintech.entity.Transaction;
import com.agrimax.fintech.entity.Wallet;
import com.agrimax.fintech.service.WalletService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WalletControllerTopUpTest {

    @Mock
    private WalletService walletService;

    @Test
    void validTopUpCreditsWalletAndReturnsUpdatedBalance() {
        UUID userId = UUID.randomUUID();
        Principal principal = userId::toString;
        BigDecimal amount = new BigDecimal("50000");

        Wallet updated = Wallet.builder()
                .userId(userId)
                .balance(amount)
                .currency("PKR")
                .build();

        when(walletService.credit(
                eq(userId),
                eq(amount),
                eq("JAZZCASH wallet top-up"),
                isNull(),
                eq("WALLET_TOPUP"),
                isNull()))
                .thenReturn(Transaction.builder().id(UUID.randomUUID()).type("CREDIT").amount(amount).build());
        when(walletService.getOrCreateWallet(userId)).thenReturn(updated);

        WalletController controller = new WalletController(walletService, true);
        ResponseEntity<ApiResponse<Wallet>> response = controller.topUp(
                new WalletController.TopUpRequest(amount, "JAZZCASH", null, null),
                principal);

        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertTrue(response.getBody().isSuccess());
        assertEquals(amount, response.getBody().getData().getBalance());
    }

    @Test
    void outOfBoundsTopUpThrowsBadRequest() {
        UUID userId = UUID.randomUUID();
        Principal principal = userId::toString;
        WalletController controller = new WalletController(walletService, true);

        assertThrows(BadRequestException.class, () -> controller.topUp(
                new WalletController.TopUpRequest(new BigDecimal("50"), "JAZZCASH", null, null),
                principal));
        assertThrows(BadRequestException.class, () -> controller.topUp(
                new WalletController.TopUpRequest(new BigDecimal("6000000"), "JAZZCASH", null, null),
                principal));
        verifyNoInteractions(walletService);
    }

    @Test
    void disabledSelfTopUpThrowsBadRequestWithoutCrediting() {
        UUID userId = UUID.randomUUID();
        Principal principal = userId::toString;
        WalletController controller = new WalletController(walletService, false);

        assertThrows(BadRequestException.class, () -> controller.topUp(
                new WalletController.TopUpRequest(new BigDecimal("1000"), "RAAST", null, null),
                principal));
        verifyNoInteractions(walletService);
    }
}
