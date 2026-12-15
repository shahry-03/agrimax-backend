package com.agrimax.fintech.controller;

import com.agrimax.common.dto.ApiResponse;
import com.agrimax.common.dto.PaginationSupport;
import com.agrimax.common.exception.BadRequestException;
import com.agrimax.common.ratelimit.RateLimit;
import com.agrimax.fintech.entity.Transaction;
import com.agrimax.fintech.entity.Wallet;
import com.agrimax.fintech.service.WalletService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/wallet")
public class WalletController {

    private static final BigDecimal MIN_TOPUP = new BigDecimal("100");
    private static final BigDecimal MAX_TOPUP = new BigDecimal("5000000");
    private static final Set<String> ALLOWED_METHODS = Set.of(
            "JAZZCASH", "EASYPAISA", "RAAST", "BANK_TRANSFER", "DEMO_TOPUP"
    );

    private final WalletService walletService;
    private final boolean selfTopUpEnabled;

    public WalletController(WalletService walletService) {
        this(walletService, true);
    }

    @Autowired
    public WalletController(
            WalletService walletService,
            @Value("${agrimax.payments.self-topup-enabled:true}") boolean selfTopUpEnabled) {
        this.walletService = walletService;
        this.selfTopUpEnabled = selfTopUpEnabled;
    }

    public record TopUpRequest(
            BigDecimal amount,
            String method,
            String reference,
            String idempotencyKey
    ) {}

    @GetMapping("/balance")
    public ResponseEntity<ApiResponse<Wallet>> getBalance(Principal principal) {
        UUID userId = UUID.fromString(principal.getName());
        return ResponseEntity.ok(ApiResponse.success(
                walletService.getOrCreateWallet(userId), "Wallet loaded", "والیٹ لوڈ ہوگیا"));
    }

    @PostMapping("/topup")
    @RateLimit(name = "wallet-topup", capacity = 20, refillTokens = 20,
               refillPeriod = 1, refillUnit = RateLimit.RefillUnit.HOURS)
    public ResponseEntity<ApiResponse<Wallet>> topUp(
            @RequestBody(required = false) TopUpRequest request,
            Principal principal) {
        if (!selfTopUpEnabled) {
            throw new BadRequestException("Direct wallet top-up is disabled; please use an approved payment gateway.");
        }
        if (request == null || request.amount() == null) {
            throw new BadRequestException("Top-up amount is required (minimum PKR 100).");
        }
        BigDecimal amount = request.amount();
        if (amount.compareTo(MIN_TOPUP) < 0 || amount.compareTo(MAX_TOPUP) > 0) {
            throw new BadRequestException("Top-up amount must be between PKR 100 and PKR 5,000,000.");
        }

        UUID userId = UUID.fromString(principal.getName());
        String rawMethod = request.method() != null
                ? request.method().trim().toUpperCase(Locale.ROOT)
                : "JAZZCASH";
        String normalizedMethod = ALLOWED_METHODS.contains(rawMethod) ? rawMethod : "JAZZCASH";

        String ref = request.reference() != null ? request.reference().trim() : "";
        String description = normalizedMethod + " wallet top-up" + (ref.isEmpty() ? "" : " (" + ref + ")");
        String idempotencyKey = (request.idempotencyKey() != null && !request.idempotencyKey().isBlank())
                ? "TOPUP:" + userId + ":" + request.idempotencyKey().trim()
                : null;

        walletService.credit(userId, amount, description, null, "WALLET_TOPUP", idempotencyKey);
        Wallet updatedWallet = walletService.getOrCreateWallet(userId);

        String formattedAmt = amount.stripTrailingZeros().toPlainString();
        return ResponseEntity.ok(ApiResponse.success(
                updatedWallet,
                "PKR " + formattedAmt + " added to your wallet via " + normalizedMethod,
                "آپ کے والیٹ میں " + formattedAmt + " روپے کامیابی سے شامل کر دیے گئے"));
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
