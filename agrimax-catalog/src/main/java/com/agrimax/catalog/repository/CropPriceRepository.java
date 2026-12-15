package com.agrimax.catalog.repository;

import com.agrimax.catalog.entity.CropPrice;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CropPriceRepository extends JpaRepository<CropPrice, UUID> {
    @EntityGraph(attributePaths = "crop")
    Optional<CropPrice> findTopByCrop_IdOrderByPriceDateDesc(UUID cropId);

    @EntityGraph(attributePaths = "crop")
    List<CropPrice> findByCrop_IdOrderByPriceDateDesc(UUID cropId);

    @Query("""
            SELECT p FROM CropPrice p
            JOIN FETCH p.crop c
            WHERE c.id = :cropId
            ORDER BY CASE WHEN p.source = 'MANUAL' THEN 1 ELSE 0 END ASC,
                     p.priceDate DESC,
                     p.fetchedAt DESC NULLS LAST,
                     p.createdAt DESC
            """)
    List<CropPrice> findLatestByCropId(@Param("cropId") UUID cropId, Pageable pageable);

    @Query("""
            SELECT p FROM CropPrice p
            JOIN FETCH p.crop c
            WHERE c.isActive = true
            ORDER BY CASE WHEN p.source = 'MANUAL' THEN 1 ELSE 0 END ASC,
                     p.priceDate DESC,
                     p.fetchedAt DESC NULLS LAST,
                     p.createdAt DESC
            """)
    List<CropPrice> findAllWithCropOrdered();

    Optional<CropPrice> findByCrop_IdAndPriceDateAndSource(UUID cropId, LocalDate priceDate, String source);

    void deleteByCrop_IdAndSource(UUID cropId, String source);
}
