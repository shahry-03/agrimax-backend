package com.agrimax.marketplace.repository;

import com.agrimax.marketplace.entity.Bid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface BidRepository extends JpaRepository<Bid, UUID> {

    @EntityGraph(attributePaths = "post")
    List<Bid> findByPost_IdOrderByBidPriceDesc(UUID postId);

    @EntityGraph(attributePaths = "post")
    Page<Bid> findByPost_IdOrderByBidPriceDesc(UUID postId, Pageable pageable);

    @EntityGraph(attributePaths = "post")
    List<Bid> findByBuyerIdOrderByCreatedAtDesc(UUID buyerId);

    @EntityGraph(attributePaths = "post")
    Page<Bid> findByBuyerIdOrderByCreatedAtDesc(UUID buyerId, Pageable pageable);

    @Modifying
    @Query("UPDATE Bid b SET b.status = 'REJECTED' WHERE b.post.id = :postId AND b.id <> :acceptedBidId AND UPPER(b.status) = 'PENDING'")
    int rejectOtherPendingBids(@Param("postId") UUID postId, @Param("acceptedBidId") UUID acceptedBidId);

    // ── 🆕 Dashboard queries ──
    long countByPost_SellerId(UUID sellerId);
    long countByPost_SellerIdAndStatus(UUID sellerId, String status);
    long countByBuyerId(UUID buyerId);
    long countByBuyerIdAndStatus(UUID buyerId, String status);
    long countByStatus(String status);

    @EntityGraph(attributePaths = "post")
    List<Bid> findTop5ByBuyerIdOrderByCreatedAtDesc(UUID buyerId);
}