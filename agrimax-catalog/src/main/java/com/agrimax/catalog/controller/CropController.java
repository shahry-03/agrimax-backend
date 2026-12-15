package com.agrimax.catalog.controller;

import com.agrimax.catalog.entity.Crop;
import com.agrimax.catalog.entity.CropPrice;
import com.agrimax.catalog.service.CropService;
import com.agrimax.catalog.service.LiveMarketPriceSyncService;
import com.agrimax.common.dto.ApiResponse;
import com.agrimax.common.ratelimit.RateLimit;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/crops")
@RequiredArgsConstructor
public class CropController {

    private final CropService cropService;
    private final LiveMarketPriceSyncService liveMarketPriceSyncService;

    @GetMapping("/public/list")
    public ResponseEntity<ApiResponse<List<Crop>>> listCrops() {
        return ResponseEntity.ok(ApiResponse.success(
                cropService.getAllActiveCrops(), "Crops loaded", "فصلیں لوڈ ہوگئیں"));
    }

    @GetMapping("/public/{id}/price")
    public ResponseEntity<ApiResponse<CropPrice>> getLatestPrice(@PathVariable UUID id) {
        CropPrice price = cropService.getLatestPrice(id)
                .orElse(null);
        return ResponseEntity.ok(ApiResponse.success(price, "Price loaded", "قیمت لوڈ ہوگئی"));
    }

    @GetMapping("/public/prices")
    public ResponseEntity<ApiResponse<List<CropPrice>>> getAllLatestPrices() {
        return ResponseEntity.ok(ApiResponse.success(
                cropService.getLatestPricesForAllCrops(),
                "Live crop prices loaded",
                "تازہ ترین فصل قیمتیں لوڈ ہوگئیں"));
    }

    @PostMapping("/public/refresh-prices")
    @RateLimit(name = "price-refresh", capacity = 6, refillTokens = 6,
               refillPeriod = 1, refillUnit = RateLimit.RefillUnit.MINUTES)
    public ResponseEntity<ApiResponse<Map<String, Object>>> refreshLivePrices() {
        var sync = liveMarketPriceSyncService.syncIfStale();
        List<CropPrice> prices = cropService.getLatestPricesForAllCrops();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("prices", prices);
        payload.put("syncedCount", sync.syncedCount());
        payload.put("lastSyncedAt", sync.lastSyncedAt() != null ? sync.lastSyncedAt().toString() : null);
        payload.put("fromCache", sync.fromCache());

        return ResponseEntity.ok(ApiResponse.success(
                payload,
                "Live market prices synchronized",
                "منڈی کی تازہ قیمتیں اپڈیٹ ہوگئیں"));
    }
}
