package com.agrimax.ai.rag.repository;

import com.agrimax.ai.rag.entity.KnowledgeDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface KnowledgeDocumentRepository extends JpaRepository<KnowledgeDocument, UUID> {

    @Query("""
            SELECT d FROM KnowledgeDocument d
            WHERE d.scope = 'GLOBAL'
               OR (:userId IS NOT NULL AND d.scope = 'USER' AND d.ownerUserId = :userId)
               OR (:sessionId IS NOT NULL AND d.scope = 'SESSION' AND d.sessionId = :sessionId)
            ORDER BY d.createdAt DESC
            """)
    List<KnowledgeDocument> findAccessibleCandidates(
            @Param("userId") UUID userId,
            @Param("sessionId") String sessionId,
            Pageable pageable
    );

    Page<KnowledgeDocument> findByScopeOrderByCreatedAtDesc(String scope, Pageable pageable);

    Page<KnowledgeDocument> findByScopeAndOwnerUserIdOrderByCreatedAtDesc(String scope, UUID ownerUserId, Pageable pageable);

    long countByScope(String scope);

    long countByScopeAndOwnerUserId(String scope, UUID ownerUserId);

    List<KnowledgeDocument> findByScopeAndTitle(String scope, String title);

    boolean existsByScopeAndOwnerUserIdAndSourceTypeAndContent(
            String scope, UUID ownerUserId, String sourceType, String content);

    boolean existsByScopeAndSessionIdAndSourceTypeAndContent(
            String scope, String sessionId, String sourceType, String content);

    @Modifying
    void deleteByScopeAndTitle(String scope, String title);

    @Modifying
    void deleteByScopeAndOwnerUserIdAndSourceType(String scope, UUID ownerUserId, String sourceType);

    @Modifying
    void deleteByScopeAndSessionIdAndSourceType(String scope, String sessionId, String sourceType);
}
