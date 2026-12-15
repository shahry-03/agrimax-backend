package com.agrimax.ai.rag.controller;

import com.agrimax.ai.rag.dto.RagContext;
import com.agrimax.ai.rag.entity.ConversationTurn;
import com.agrimax.ai.rag.entity.KnowledgeDocument;
import com.agrimax.ai.rag.service.RagPipelineService;
import com.agrimax.common.dto.ApiResponse;
import com.agrimax.common.exception.BadRequestException;
import com.agrimax.common.exception.UnauthorizedException;
import com.agrimax.common.ratelimit.RateLimit;
import com.agrimax.identity.entity.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai/rag")
@RequiredArgsConstructor
public class RagController {

    private final RagPipelineService ragPipelineService;

    public record IngestRequest(
            @NotBlank String title,
            @NotBlank String content,
            String scope,
            String sourceType,
            String language,
            Map<String, Object> metadata
    ) {}

    public record SearchRequest(
            @NotBlank String query,
            Integer topK
    ) {}

    public record FeedbackRequest(
            @NotBlank String question,
            String previousAnswer,
            @NotBlank String rating,
            String correction,
            String scope,
            String sessionId
    ) {}

    public record DocumentSummary(
            UUID id,
            String title,
            String content,
            String scope,
            String sourceType,
            Integer chunkIndex,
            String language,
            Instant createdAt
    ) {
        public static DocumentSummary from(KnowledgeDocument d) {
            return new DocumentSummary(
                    d.getId(),
                    d.getTitle(),
                    d.getContent(),
                    d.getScope(),
                    d.getSourceType(),
                    d.getChunkIndex(),
                    d.getLanguage(),
                    d.getCreatedAt()
            );
        }
    }

    public record TurnSummary(
            UUID id,
            String role,
            String content,
            String intent,
            String language,
            Instant createdAt
    ) {
        public static TurnSummary from(ConversationTurn t) {
            return new TurnSummary(
                    t.getId(),
                    t.getRole(),
                    t.getContent(),
                    t.getIntent(),
                    t.getLanguage(),
                    t.getCreatedAt()
            );
        }
    }

    @PostMapping("/documents")
    @RateLimit(name = "rag-ingest", capacity = 10, refillTokens = 10,
               refillPeriod = 1, refillUnit = RateLimit.RefillUnit.MINUTES)
    public ResponseEntity<ApiResponse<Map<String, Object>>> ingestDocument(
            @Valid @RequestBody IngestRequest request,
            @AuthenticationPrincipal User user) {

        if (request.content().length() > 50_000) {
            throw new BadRequestException("Document content must not exceed 50,000 characters");
        }

        boolean isAdmin = isAdmin(user);
        String requestedScope = request.scope() != null
                ? request.scope().trim().toUpperCase(Locale.ROOT)
                : "USER";

        if ("GLOBAL".equals(requestedScope) && !isAdmin) {
            throw new UnauthorizedException("Only administrators can ingest GLOBAL knowledge documents");
        }
        String effectiveScope = "GLOBAL".equals(requestedScope) ? "GLOBAL" : "USER";
        UUID ownerId = "USER".equals(effectiveScope) && user != null ? user.getId() : null;

        List<KnowledgeDocument> saved = ragPipelineService.ingestDocument(
                request.title(),
                request.content(),
                effectiveScope,
                request.sourceType(),
                ownerId,
                null,
                request.language(),
                request.metadata()
        );

        UUID parentDocId = saved.isEmpty() ? null : saved.get(0).getParentDocId();
        return ResponseEntity.ok(ApiResponse.success(
                Map.of(
                        "chunksIngested", saved.size(),
                        "parentDocId", parentDocId != null ? parentDocId.toString() : "",
                        "scope", effectiveScope
                ),
                "Document ingested into RAG knowledge base",
                "دستاویز RAG نالج بیس میں محفوظ کر دی گئی"
        ));
    }

    @GetMapping("/documents")
    public ResponseEntity<ApiResponse<List<DocumentSummary>>> listDocuments(
            @RequestParam(defaultValue = "USER") String scope,
            @AuthenticationPrincipal User user) {
        UUID userId = user != null ? user.getId() : null;
        List<DocumentSummary> docs = ragPipelineService.listDocuments(scope, userId, isAdmin(user))
                .stream()
                .map(DocumentSummary::from)
                .toList();
        return ResponseEntity.ok(ApiResponse.success(
                docs,
                "RAG documents loaded",
                "RAG دستاویزات لوڈ ہو گئیں"
        ));
    }

    @DeleteMapping("/documents/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteDocument(
            @PathVariable UUID id,
            @AuthenticationPrincipal User user) {
        UUID userId = user != null ? user.getId() : null;
        ragPipelineService.deleteDocument(id, userId, isAdmin(user));
        return ResponseEntity.ok(ApiResponse.success(
                "Document deleted",
                "دستاویز حذف کر دی گئی"
        ));
    }

    @PostMapping("/search")
    @RateLimit(name = "rag-search", capacity = 30, refillTokens = 30,
               refillPeriod = 1, refillUnit = RateLimit.RefillUnit.MINUTES)
    public ResponseEntity<ApiResponse<Map<String, Object>>> search(
            @Valid @RequestBody SearchRequest request,
            @AuthenticationPrincipal User user) {
        UUID userId = user != null ? user.getId() : null;
        String sessionId = userId != null ? userId.toString() : null;
        RagContext ctx = ragPipelineService.retrieveContext(
                request.query(), userId, sessionId, request.topK());

        return ResponseEntity.ok(ApiResponse.success(
                Map.of(
                        "chunks", ctx.chunks(),
                        "sourceTitles", ctx.sourceTitles(),
                        "recentTurns", ctx.recentTurns().stream().map(TurnSummary::from).toList()
                ),
                "RAG retrieval completed",
                "متعلقہ معلومات حاصل کر لی گئیں"
        ));
    }

    @GetMapping("/memory")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMemory(
            @AuthenticationPrincipal User user) {
        UUID userId = user != null ? user.getId() : null;
        String sessionId = userId != null ? userId.toString() : null;
        List<TurnSummary> turns = ragPipelineService.loadRecentTurns(userId, sessionId, 20)
                .stream()
                .map(TurnSummary::from)
                .toList();
        Map<String, Object> stats = ragPipelineService.getStats(userId);
        return ResponseEntity.ok(ApiResponse.success(
                Map.of("recentTurns", turns, "stats", stats),
                "AI memory loaded",
                "AI یادداشت لوڈ ہو گئی"
        ));
    }

    @DeleteMapping("/memory")
    public ResponseEntity<ApiResponse<Void>> clearMemory(
            @AuthenticationPrincipal User user) {
        UUID userId = user != null ? user.getId() : null;
        String sessionId = userId != null ? userId.toString() : null;
        ragPipelineService.clearUserMemory(userId, sessionId);
        return ResponseEntity.ok(ApiResponse.success(
                "AI memory cleared",
                "AI یادداشت صاف کر دی گئی"
        ));
    }

    @PostMapping("/feedback")
    @RateLimit(name = "rag-feedback", capacity = 20, refillTokens = 20,
               refillPeriod = 1, refillUnit = RateLimit.RefillUnit.MINUTES)
    public ResponseEntity<ApiResponse<Map<String, Object>>> submitFeedback(
            @Valid @RequestBody FeedbackRequest request,
            @AuthenticationPrincipal User user) {
        UUID userId = user != null ? user.getId() : null;
        String effectiveSessionId = (request.sessionId() != null && !request.sessionId().isBlank())
                ? request.sessionId().trim()
                : (userId != null ? userId.toString() : "anonymous");

        Map<String, Object> result = ragPipelineService.recordFeedbackAndLearn(
                userId,
                effectiveSessionId,
                isAdmin(user),
                request.question(),
                request.previousAnswer(),
                request.rating(),
                request.correction(),
                request.scope()
        );

        return ResponseEntity.ok(ApiResponse.success(
                result,
                "Feedback recorded and learned",
                "فیڈبیک محفوظ ہو گیا اور AI نے اس سے سیکھ لیا"
        ));
    }

    @GetMapping("/stats")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getStats(
            @AuthenticationPrincipal User user) {
        UUID userId = user != null ? user.getId() : null;
        return ResponseEntity.ok(ApiResponse.success(
                ragPipelineService.getStats(userId),
                "RAG stats loaded",
                "RAG اعداد و شمار لوڈ ہو گئے"
        ));
    }

    private boolean isAdmin(User user) {
        return user != null && "ADMIN".equalsIgnoreCase(user.getRole());
    }
}
