package com.agrimax.catalog.service;

import com.agrimax.catalog.dto.LivePriceQuote;
import com.agrimax.catalog.entity.Crop;
import com.agrimax.catalog.entity.CropPrice;
import com.agrimax.catalog.repository.CropPriceRepository;
import com.agrimax.catalog.repository.CropRepository;
import com.agrimax.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CropService {

    private final CropRepository cropRepository;
    private final CropPriceRepository priceRepository;

    @Transactional(readOnly = true)
    public List<Crop> getAllActiveCrops() {
        return cropRepository.findByIsActiveTrue();
    }

    @Transactional(readOnly = true)
    public Crop findCropByName(String name) {
        return cropRepository.findByNameEnIgnoreCase(name)
                .or(() -> cropRepository.findByNameUrIgnoreCase(name))
                .orElseThrow(() -> new ResourceNotFoundException("Crop not found: " + name));
    }

    @Transactional(readOnly = true)
    public Optional<CropPrice> getLatestPrice(UUID cropId) {
        return priceRepository.findLatestByCropId(cropId, PageRequest.of(0, 1))
                .stream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public List<CropPrice> getLatestPricesForAllCrops() {
        List<CropPrice> ordered = priceRepository.findAllWithCropOrdered();
        Map<UUID, CropPrice> latestByCrop = new LinkedHashMap<>();
        for (CropPrice cp : ordered) {
            if (cp.getCrop() != null && cp.getCrop().getId() != null) {
                latestByCrop.putIfAbsent(cp.getCrop().getId(), cp);
            }
        }
        return new ArrayList<>(latestByCrop.values());
    }

    @Transactional
    public Optional<CropPrice> upsertLivePrice(String cropNameEn, LivePriceQuote quote) {
        if (cropNameEn == null || quote == null || quote.avgPrice() == null) {
            return Optional.empty();
        }
        Optional<Crop> cropOpt = cropRepository.findByNameEnIgnoreCase(cropNameEn);
        if (cropOpt.isEmpty()) {
            log.debug("Skipping live price for unseeded crop: {}", cropNameEn);
            return Optional.empty();
        }

        Crop crop = cropOpt.get();
        priceRepository.deleteByCrop_IdAndSource(crop.getId(), "MANUAL");

        Optional<CropPrice> previousLatest = priceRepository
                .findLatestByCropId(crop.getId(), PageRequest.of(0, 1))
                .stream()
                .findFirst();

        String safeMarket = truncate(quote.marketName(), 100);
        String safeSource = truncate(quote.source(), 50);

        Optional<CropPrice> existingSameKey = priceRepository
                .findByCrop_IdAndPriceDateAndSource(crop.getId(), quote.priceDate(), safeSource);

        Instant now = Instant.now();
        if (existingSameKey.isPresent()) {
            CropPrice entity = existingSameKey.get();
            BigDecimal computedChange = quote.changePercent() != null
                    ? quote.changePercent()
                    : computePercentDelta(entity.getAvgPrice(), quote.avgPrice())
                            .orElse(entity.getChangePercent() != null ? entity.getChangePercent() : BigDecimal.ZERO);
            entity.setMarketName(safeMarket);
            entity.setMinPrice(quote.minPrice());
            entity.setMaxPrice(quote.maxPrice());
            entity.setAvgPrice(quote.avgPrice());
            entity.setChangePercent(computedChange);
            entity.setFetchedAt(now);
            return Optional.of(priceRepository.save(entity));
        }

        BigDecimal changePercent = quote.changePercent() != null
                ? quote.changePercent()
                : previousLatest
                        .flatMap(prev -> computePercentDelta(prev.getAvgPrice(), quote.avgPrice()))
                        .orElse(BigDecimal.ZERO);

        CropPrice created = CropPrice.builder()
                .crop(crop)
                .marketName(safeMarket)
                .minPrice(quote.minPrice())
                .maxPrice(quote.maxPrice())
                .avgPrice(quote.avgPrice())
                .changePercent(changePercent)
                .source(safeSource)
                .priceDate(quote.priceDate())
                .fetchedAt(now)
                .build();

        return Optional.of(priceRepository.save(created));
    }

    @Transactional(readOnly = true)
    public Crop getCropById(UUID cropId) {
        return cropRepository.findById(cropId)
                .orElseThrow(() -> new ResourceNotFoundException("Crop not found: " + cropId));
    }

    private Optional<BigDecimal> computePercentDelta(BigDecimal previous, BigDecimal current) {
        if (previous == null || current == null || previous.compareTo(BigDecimal.ZERO) <= 0) {
            return Optional.empty();
        }
        BigDecimal delta = current.subtract(previous)
                .divide(previous, 6, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP);
        return Optional.of(delta);
    }

    private String truncate(String val, int maxLen) {
        if (val == null) return null;
        return val.length() <= maxLen ? val : val.substring(0, maxLen);
    }
}
