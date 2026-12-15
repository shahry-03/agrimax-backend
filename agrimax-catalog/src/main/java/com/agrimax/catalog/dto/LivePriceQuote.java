package com.agrimax.catalog.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Normalized live market price quote produced by external market data providers.
 */
public record LivePriceQuote(
        String marketName,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        BigDecimal avgPrice,
        BigDecimal changePercent,
        String source,
        LocalDate priceDate
) {
}
