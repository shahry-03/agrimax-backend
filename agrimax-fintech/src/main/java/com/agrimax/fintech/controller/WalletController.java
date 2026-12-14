package com.agrimax.fintech.controller;

import com.agrimax.common.dto.ApiResponse;
import com.agrimax.common.dto.PaginationSupport;
import com.agrimax.fintech.entity.Transaction;
import com.agrimax.fintech.entity.Wallet;
import com.agrimax.fintech.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/wallet")
@RequiredArgsConstructor
public class WalletController {

    private final WalletService walletService;

    @GetMapping("/balance")
    public ResponseEntity<ApiResponse<Wallet>> getBalance(Principal principal) {
        UUID userId = UUID.fromString(principal.getName());
        return ResponseEntity.ok(ApiResponse.success(
                walletService.getOrCreateWallet(userId), "Wallet loaded", "والیٹ لوڈ ہوگیا"));
    }

    @GetMapping("/transactions")
    public ResponseEntity<ApiResponse<List<Transaction>>> getTransactions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            Principal principal) {
        UUID userId = UUID.fromString(principal.getName());
        return PaginationSupport.ok(
                walletService.getTransactions(userId, PaginationSupport.bounded(page, size)),
                "Transactions loaded", "لین دین لوڈ ہوگئے");
    }
}

