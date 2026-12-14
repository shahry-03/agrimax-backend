package com.agrimax.marketplace.repository;

import com.agrimax.marketplace.entity.Deal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DealRepository extends JpaRepository<Deal, UUID> {

    @EntityGraph(attributePaths = {"post", "bid", "bid.post"})
    List<Deal> findBySellerIdOrBuyerIdOrderByCreatedAtDesc(UUID sellerId, UUID buyerId);

    @EntityGraph(attributePaths = {"post", "bid", "bid.post"})
    Page<Deal> findBySellerIdOrBuyerIdOrderByCreatedAtDesc(UUID sellerId, UUID buyerId, Pageable pageable);

    @EntityGraph(attributePaths = {"post", "bid", "bid.post"})
    Optional<Deal> findWithDetailsById(UUID id);

    List<Deal> findBySellerIdOrderByCreatedAtDesc(UUID sellerId);
    List<Deal> findByBuyerIdOrderByCreatedAtDesc(UUID buyerId);

    // ── 🆕 Dashboard queries ──
    long countBySellerIdAndStatus(UUID sellerId, String status);
    long countByBuyerIdAndStatus(UUID buyerId, String status);
    long countByStatus(String status);

    @EntityGraph(attributePaths = {"post", "bid", "bid.post"})
    List<Deal> findTop5BySellerIdOrBuyerIdOrderByCreatedAtDesc(UUID sellerId, UUID buyerId);

    @Query("""
        SELECT COALESCE(SUM(d.finalPrice), 0) FROM Deal d
        WHERE d.sellerId = :sellerId AND d.status = 'COMPLETED'
        """)
    BigDecimal sumEarningsBySeller(@Param("sellerId") UUID sellerId);

    @Query("""
        SELECT COALESCE(SUM(d.finalPrice), 0) FROM Deal d
        WHERE d.buyerId = :buyerId AND d.status = 'COMPLETED'
        """)
    BigDecimal sumSpentByBuyer(@Param("buyerId") UUID buyerId);

    @Query("""
        SELECT COALESCE(SUM(d.finalPrice), 0) FROM Deal d
        WHERE d.status = 'COMPLETED'
        """)
    BigDecimal sumCompletedDealVolume();
}