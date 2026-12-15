package com.agrimax.ai.rag.service;

import com.agrimax.ai.rag.dto.ConversationRecordedEvent;
import com.agrimax.ai.rag.dto.RagContext;
import com.agrimax.ai.rag.dto.RetrievedChunk;
import com.agrimax.ai.rag.entity.AiFeedback;
import com.agrimax.ai.rag.entity.ConversationTurn;
import com.agrimax.ai.rag.entity.KnowledgeDocument;
import com.agrimax.ai.rag.repository.AiFeedbackRepository;
import com.agrimax.ai.rag.repository.ConversationTurnRepository;
import com.agrimax.ai.rag.repository.KnowledgeDocumentRepository;
import com.agrimax.common.exception.ResourceNotFoundException;
import com.agrimax.common.exception.UnauthorizedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Core Hybrid RAG Pipeline:
 * 1. Chunk & embed global project knowledge and user/session memory into PostgreSQL.
 * 2. Persist conversation turns across sessions and server restarts.
 * 3. Retrieve relevant knowledge + recent history via hybrid semantic + lexical scoring.
 */
@Slf4j
@Service
public class RagPipelineService {

    private static final int MAX_RAG_CANDIDATES = 200;
    private static final int MAX_LIST_DOCUMENTS = 100;
    private static final int MAX_TOP_K = 20;

    private static final Set<String> TRIVIAL_INTENTS = Set.of(
            "STOP_LISTENING", "GO_BACK", "NAVIGATE"
    );

    private static final Map<String, List<String>> CROSS_LINGUAL_SYNONYMS = Map.ofEntries(
            Map.entry("kisne", List.of("creator", "owner", "created", "built", "shahrayar")),
            Map.entry("banaya", List.of("creator", "created", "built", "owner", "shahrayar")),
            Map.entry("bnaya", List.of("creator", "created", "built", "owner", "shahrayar")),
            Map.entry("malik", List.of("owner", "creator", "founder", "shahrayar")),
            Map.entry("کس", List.of("who", "creator", "owner", "shahrayar")),
            Map.entry("بنایا", List.of("created", "built", "creator", "shahrayar")),
            Map.entry("بنائی", List.of("created", "built", "creator", "shahrayar")),
            Map.entry("مالک", List.of("owner", "creator", "founder", "shahrayar")),
            Map.entry("خالق", List.of("creator", "owner", "founder", "shahrayar")),
            Map.entry("کیوں", List.of("why", "mission", "purpose")),
            Map.entry("kyun", List.of("why", "mission", "purpose")),
            Map.entry("kyon", List.of("why", "mission", "purpose")),
            Map.entry("مقصد", List.of("mission", "purpose", "why")),
            Map.entry("maqsad", List.of("mission", "purpose", "why")),
            Map.entry("کیسے", List.of("how", "built", "architecture", "stack")),
            Map.entry("kaise", List.of("how", "built", "architecture", "stack")),
            Map.entry("گندم", List.of("wheat", "gandum", "crop")),
            Map.entry("gandum", List.of("wheat", "crop")),
            Map.entry("gehu", List.of("wheat", "crop")),
            Map.entry("چاول", List.of("rice", "chawal", "basmati")),
            Map.entry("chawal", List.of("rice", "basmati")),
            Map.entry("کپاس", List.of("cotton", "kapas")),
            Map.entry("kapas", List.of("cotton")),
            Map.entry("کھاد", List.of("fertilizer", "urea", "dap")),
            Map.entry("khad", List.of("fertilizer", "urea", "dap")),
            Map.entry("موسم", List.of("weather", "season", "climate")),
            Map.entry("mausam", List.of("weather", "season")),
            Map.entry("قیمت", List.of("price", "mandi", "rate")),
            Map.entry("keemat", List.of("price", "mandi", "rate")),
            Map.entry("بیماری", List.of("disease", "pest", "rust")),
            Map.entry("bimari", List.of("disease", "pest"))
    );

    private final KnowledgeDocumentRepository docRepo;
    private final ConversationTurnRepository turnRepo;
    private final TextChunker chunker;
    private final EmbeddingService embeddingService;

    @Autowired(required = false)
    private AiFeedbackRepository feedbackRepo;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    private final boolean enabled;
    private final int chunkSize;
    private final int chunkOverlap;
    private final int defaultTopK;
    private final int defaultRecentTurns;
    private final double minScore;

    @Autowired
    public RagPipelineService(
            KnowledgeDocumentRepository docRepo,
            ConversationTurnRepository turnRepo,
            TextChunker chunker,
            EmbeddingService embeddingService,
            @Value("${agrimax.ai.rag.enabled:true}") boolean enabled,
            @Value("${agrimax.ai.rag.chunk-size:600}") int chunkSize,
            @Value("${agrimax.ai.rag.chunk-overlap:100}") int chunkOverlap,
            @Value("${agrimax.ai.rag.top-k:5}") int defaultTopK,
            @Value("${agrimax.ai.rag.recent-turns:10}") int defaultRecentTurns,
            @Value("${agrimax.ai.rag.min-score:0.12}") double minScore) {
        this.docRepo = docRepo;
        this.turnRepo = turnRepo;
        this.chunker = chunker;
        this.embeddingService = embeddingService;
        this.enabled = enabled;
        this.chunkSize = chunkSize;
        this.chunkOverlap = chunkOverlap;
        this.defaultTopK = defaultTopK;
        this.defaultRecentTurns = defaultRecentTurns;
        this.minScore = minScore;
    }

    public boolean isEnabled() {
        return enabled;
    }

    // Intentionally non-transactional so HikariCP DB connections are not held open during external embedding HTTP calls.
    public List<KnowledgeDocument> ingestDocument(
            String title,
            String content,
            String scope,
            String sourceType,
            UUID ownerUserId,
            String sessionId,
            String language,
            Map<String, Object> metadata) {

        if (content == null || content.isBlank()) {
            return List.of();
        }

        String safeScope = normalizeScope(scope);
        String safeTitle = (title != null && !title.isBlank()) ? title.trim() : "AgriMax Knowledge";
        String safeSource = (sourceType != null && !sourceType.isBlank()) ? sourceType.trim() : "PLATFORM_DOC";
        String safeLang = (language != null && !language.isBlank()) ? language.trim() : "en";

        UUID parentId = UUID.randomUUID();
        List<String> chunks = chunker.chunk(content, chunkSize, chunkOverlap);
        List<KnowledgeDocument> toSave = new ArrayList<>(chunks.size());

        for (int i = 0; i < chunks.size(); i++) {
            String piece = chunks.get(i);
            EmbeddingService.EmbeddingVector vec = embeddingService.embed(safeTitle + "\n" + piece);
            toSave.add(KnowledgeDocument.builder()
                    .scope(safeScope)
                    .ownerUserId("USER".equals(safeScope) ? ownerUserId : null)
                    .sessionId("SESSION".equals(safeScope) ? sessionId : null)
                    .sourceType(safeSource)
                    .title(safeTitle)
                    .content(piece)
                    .chunkIndex(i)
                    .parentDocId(parentId)
                    .language(safeLang)
                    .metadata(metadata)
                    .embeddingJson(embeddingService.toJson(vec.values()))
                    .embeddingModel(vec.model())
                    .build());
        }

        List<KnowledgeDocument> saved = docRepo.saveAll(toSave);
        log.info("[RAG] Ingested '{}' (scope={}, source={}, chunks={})", safeTitle, safeScope, safeSource, saved.size());
        return saved;
    }

    // Intentionally non-transactional across the outer method so embedding HTTP calls do not pin DB connections.
    public void recordTurnAndMemorize(
            String sessionId,
            UUID userId,
            String userText,
            String assistantEn,
            String assistantUr,
            String intent,
            String language) {

        if (!enabled || userText == null || userText.isBlank()) {
            return;
        }

        String safeSession = (sessionId != null && !sessionId.isBlank())
                ? sessionId
                : (userId != null ? userId.toString() : "anonymous");

        try {
            turnRepo.save(ConversationTurn.builder()
                    .sessionId(safeSession)
                    .userId(userId)
                    .role("USER")
                    .content(userText.trim())
                    .intent(intent)
                    .language(language)
                    .build());

            String reply = "ur".equalsIgnoreCase(language)
                    ? firstNonBlank(assistantUr, assistantEn)
                    : firstNonBlank(assistantEn, assistantUr);

            if (reply != null) {
                turnRepo.save(ConversationTurn.builder()
                        .sessionId(safeSession)
                        .userId(userId)
                        .role("ASSISTANT")
                        .content(reply.trim())
                        .intent(intent)
                        .language(language)
                        .build());
            }

            if (shouldMemorize(intent, userText, reply)) {
                String scope = userId != null ? "USER" : "SESSION";
                String summaryTitle = "Memory: " + truncate(userText.trim(), 60);
                String memoryBody = "User asked (" + safeIntent(intent) + "): " + userText.trim()
                        + (reply != null ? " | Assistant replied: " + truncate(reply.trim(), 240) : "");

                ingestDocument(
                        summaryTitle,
                        memoryBody,
                        scope,
                        "CONVERSATION_MEMORY",
                        userId,
                        safeSession,
                        language,
                        Map.of("intent", safeIntent(intent))
                );

                if (eventPublisher != null) {
                    eventPublisher.publishEvent(new ConversationRecordedEvent(
                            safeSession, userId, userText.trim(), reply, safeIntent(intent), language));
                }
            }
        } catch (Exception e) {
            log.warn("[RAG] Failed to persist conversation turn/memory: {}", e.getMessage());
        }
    }

    /**
     * Persists a durable learned fact or correction into the knowledge base with deduplication.
     */
    public List<KnowledgeDocument> saveLearnedFact(
            String title,
            String factContent,
            String requestedScope,
            String sourceType,
            UUID userId,
            String sessionId,
            String language) {
        if (!enabled || factContent == null || factContent.isBlank()) {
            return List.of();
        }

        String trimmed = factContent.trim();
        String safeScope;
        if ("GLOBAL".equalsIgnoreCase(requestedScope)) {
            safeScope = "GLOBAL";
        } else if (userId != null) {
            safeScope = "USER";
        } else {
            safeScope = "SESSION";
        }
        String safeSource = (sourceType != null && !sourceType.isBlank())
                ? sourceType.trim().toUpperCase(Locale.ROOT)
                : "LEARNED_FACT";

        boolean duplicate = false;
        if ("USER".equals(safeScope) && userId != null) {
            duplicate = docRepo.existsByScopeAndOwnerUserIdAndSourceTypeAndContent(
                    "USER", userId, safeSource, trimmed);
        } else if ("SESSION".equals(safeScope) && sessionId != null && !sessionId.isBlank()) {
            duplicate = docRepo.existsByScopeAndSessionIdAndSourceTypeAndContent(
                    "SESSION", sessionId, safeSource, trimmed);
        }
        if (duplicate) {
            return List.of();
        }

        return ingestDocument(
                title != null && !title.isBlank() ? title : "Learned Fact",
                trimmed,
                safeScope,
                safeSource,
                userId,
                sessionId,
                language,
                Map.of("learned", true)
        );
    }

    /**
     * Records user feedback (UP/DOWN) and converts corrections / verified answers into persistent RAG memory.
     */
    public Map<String, Object> recordFeedbackAndLearn(
            UUID userId,
            String sessionId,
            boolean isAdmin,
            String question,
            String previousAnswer,
            String rating,
            String correction,
            String requestedScope) {

        String safeRating = (rating != null && "DOWN".equalsIgnoreCase(rating.trim())) ? "DOWN" : "UP";
        String targetScope = "GLOBAL".equalsIgnoreCase(requestedScope) && isAdmin
                ? "GLOBAL"
                : (userId != null ? "USER" : "SESSION");

        UUID feedbackId = null;
        if (feedbackRepo != null) {
            AiFeedback saved = feedbackRepo.save(AiFeedback.builder()
                    .sessionId(sessionId)
                    .userId(userId)
                    .question(question.trim())
                    .previousAnswer(previousAnswer)
                    .rating(safeRating)
                    .correction(correction)
                    .scope(targetScope)
                    .build());
            feedbackId = saved.getId();
        }

        int chunksLearned = 0;
        if ("DOWN".equals(safeRating) && correction != null && !correction.isBlank()) {
            String content = "Correction for question \"" + question.trim() + "\": " + correction.trim();
            chunksLearned = saveLearnedFact(
                    "Correction: " + truncate(question.trim(), 70),
                    content,
                    targetScope,
                    "USER_CORRECTION",
                    userId,
                    sessionId,
                    "en"
            ).size();
        } else if ("UP".equals(safeRating) && previousAnswer != null && !previousAnswer.isBlank()) {
            String content = "Verified Q&A — Question: " + question.trim()
                    + " | Verified Answer: " + truncate(previousAnswer.trim(), 400);
            chunksLearned = saveLearnedFact(
                    "Verified Q&A: " + truncate(question.trim(), 70),
                    content,
                    targetScope,
                    "VERIFIED_QA",
                    userId,
                    sessionId,
                    "en"
            ).size();
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("feedbackId", feedbackId != null ? feedbackId.toString() : "");
        result.put("rating", safeRating);
        result.put("scope", targetScope);
        result.put("learned", chunksLearned > 0);
        result.put("chunksLearned", chunksLearned);
        return result;
    }

    @Transactional(readOnly = true)
    public List<ConversationTurn> loadRecentTurns(UUID userId, String sessionId, int limit) {
        if (!enabled) return List.of();
        int safeLimit = Math.max(1, Math.min(limit, 20));
        try {
            List<ConversationTurn> desc = userId != null
                    ? turnRepo.findTop20ByUserIdOrderByCreatedAtDesc(userId)
                    : (sessionId != null && !sessionId.isBlank()
                            ? turnRepo.findTop20BySessionIdOrderByCreatedAtDesc(sessionId)
                            : List.of());

            if (desc.isEmpty()) return List.of();

            int count = Math.min(safeLimit, desc.size());
            List<ConversationTurn> chronological = new ArrayList<>(desc.subList(0, count));
            Collections.reverse(chronological);
            return chronological;
        } catch (Exception e) {
            log.debug("[RAG] Could not load recent turns: {}", e.getMessage());
            return List.of();
        }
    }

    // Intentionally non-transactional so embeddingService.embed(query) does not hold a HikariCP connection.
    public RagContext retrieveContext(String query, UUID userId, String sessionId, Integer topKOverride) {
        if (!enabled || query == null || query.isBlank()) {
            return RagContext.empty();
        }

        int k = topKOverride != null && topKOverride > 0
                ? Math.min(topKOverride, MAX_TOP_K)
                : defaultTopK;
        List<ConversationTurn> recent = loadRecentTurns(userId, sessionId, defaultRecentTurns);

        List<KnowledgeDocument> candidates;
        try {
            candidates = docRepo.findAccessibleCandidates(
                    userId, sessionId, PageRequest.of(0, MAX_RAG_CANDIDATES));
        } catch (Exception e) {
            log.warn("[RAG] Candidate lookup failed: {}", e.getMessage());
            candidates = List.of();
        }

        List<RetrievedChunk> ranked = rankCandidates(query, candidates, k);
        List<String> titles = ranked.stream()
                .map(RetrievedChunk::title)
                .distinct()
                .toList();

        String formatted = formatPromptBlock(ranked, recent);
        return new RagContext(ranked, recent, formatted, titles);
    }

    @Transactional(readOnly = true)
    public List<KnowledgeDocument> listDocuments(String scope, UUID userId, boolean isAdmin) {
        String s = scope == null ? "USER" : scope.trim().toUpperCase(Locale.ROOT);
        PageRequest page = PageRequest.of(0, MAX_LIST_DOCUMENTS);
        if ("GLOBAL".equals(s)) {
            return docRepo.findByScopeOrderByCreatedAtDesc("GLOBAL", page).getContent();
        }
        if ("ALL".equals(s) && isAdmin) {
            return docRepo.findAll(PageRequest.of(0, MAX_LIST_DOCUMENTS, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
        }
        if ("ALL".equals(s)) {
            return docRepo.findAccessibleCandidates(userId, userId != null ? userId.toString() : null, page);
        }
        return userId != null
                ? docRepo.findByScopeAndOwnerUserIdOrderByCreatedAtDesc("USER", userId, page).getContent()
                : List.of();
    }

    @Transactional
    public void deleteDocument(UUID docId, UUID userId, boolean isAdmin) {
        KnowledgeDocument doc = docRepo.findById(docId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + docId));
        if ("GLOBAL".equalsIgnoreCase(doc.getScope()) && !isAdmin) {
            throw new UnauthorizedException("Admin access required to delete global knowledge");
        }
        if ("USER".equalsIgnoreCase(doc.getScope()) && !isAdmin
                && (userId == null || !userId.equals(doc.getOwnerUserId()))) {
            throw new UnauthorizedException("You can only delete your own memories");
        }
        docRepo.delete(doc);
    }

    @Transactional
    public void clearUserMemory(UUID userId, String sessionId) {
        if (userId != null) {
            turnRepo.deleteByUserId(userId);
            docRepo.deleteByScopeAndOwnerUserIdAndSourceType("USER", userId, "CONVERSATION_MEMORY");
        }
        if (sessionId != null && !sessionId.isBlank()) {
            turnRepo.deleteBySessionId(sessionId);
            docRepo.deleteByScopeAndSessionIdAndSourceType("SESSION", sessionId, "CONVERSATION_MEMORY");
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getStats(UUID userId) {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("enabled", enabled);
        stats.put("embeddingModel", embeddingService.getConfiguredModel());
        stats.put("globalChunks", docRepo.countByScope("GLOBAL"));
        stats.put("userChunks", userId != null ? docRepo.countByScopeAndOwnerUserId("USER", userId) : 0L);
        stats.put("userTurns", userId != null ? turnRepo.countByUserId(userId) : 0L);
        return stats;
    }

    private List<RetrievedChunk> rankCandidates(String query, List<KnowledgeDocument> candidates, int k) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        EmbeddingService.EmbeddingVector queryVec = embeddingService.embed(query);
        Set<String> queryTokens = expandMultilingualTokens(new HashSet<>(EmbeddingService.tokenize(query)));

        record ScoredDoc(KnowledgeDocument doc, double score) {}
        List<ScoredDoc> scored = new ArrayList<>();

        for (KnowledgeDocument doc : candidates) {
            String docText = doc.getTitle() + " " + doc.getContent();
            Set<String> docTokens = new HashSet<>(EmbeddingService.tokenize(docText));
            double lexical = computeLexicalOverlap(queryTokens, docTokens);

            double score;
            if (queryVec.model().equals(doc.getEmbeddingModel())
                    && doc.getEmbeddingJson() != null
                    && !doc.getEmbeddingJson().isBlank()) {
                double[] docVec = embeddingService.fromJson(doc.getEmbeddingJson());
                double semantic = Math.max(0.0, EmbeddingService.cosineSimilarity(queryVec.values(), docVec));
                score = 0.65 * semantic + 0.35 * lexical;
            } else {
                score = lexical;
            }

            if (score > 0.0) {
                String src = doc.getSourceType() != null ? doc.getSourceType().toUpperCase(Locale.ROOT) : "";
                if ("USER_CORRECTION".equals(src) || "LEARNED_FACT".equals(src)) {
                    score += 0.18;
                } else if ("VERIFIED_QA".equals(src)) {
                    score += 0.08;
                }
                if ("USER".equalsIgnoreCase(doc.getScope())) {
                    score += 0.05;
                }
            }

            if (score >= minScore) {
                scored.add(new ScoredDoc(doc, Math.min(1.0, score)));
            }
        }

        scored.sort((a, b) -> Double.compare(b.score(), a.score()));

        List<RetrievedChunk> results = new ArrayList<>();
        Set<String> seenFingerprints = new HashSet<>();
        for (ScoredDoc sd : scored) {
            if (results.size() >= k) break;
            String fingerprint = sd.doc().getContent().trim().toLowerCase(Locale.ROOT);
            if (fingerprint.length() > 120) fingerprint = fingerprint.substring(0, 120);
            if (!seenFingerprints.add(fingerprint)) continue;

            results.add(new RetrievedChunk(
                    sd.doc().getId(),
                    sd.doc().getTitle(),
                    sd.doc().getContent(),
                    sd.doc().getScope(),
                    sd.doc().getSourceType(),
                    Math.round(sd.score() * 1000.0) / 1000.0,
                    sd.doc().getCreatedAt()
            ));
        }
        return results;
    }

    private Set<String> expandMultilingualTokens(Set<String> tokens) {
        Set<String> expanded = new HashSet<>(tokens);
        for (String token : tokens) {
            List<String> syns = CROSS_LINGUAL_SYNONYMS.get(token);
            if (syns != null) {
                expanded.addAll(syns);
            }
        }
        return expanded;
    }

    private double computeLexicalOverlap(Set<String> queryTokens, Set<String> docTokens) {
        if (queryTokens.isEmpty() || docTokens.isEmpty()) return 0.0;
        int matches = 0;
        for (String qt : queryTokens) {
            if (docTokens.contains(qt)) {
                matches++;
            }
        }
        if (matches == 0) return 0.0;
        double recall = (double) matches / queryTokens.size();
        double jaccard = (double) matches / (queryTokens.size() + docTokens.size() - matches);
        return 0.7 * recall + 0.3 * jaccard;
    }

    private String formatPromptBlock(List<RetrievedChunk> chunks, List<ConversationTurn> recent) {
        if ((chunks == null || chunks.isEmpty()) && (recent == null || recent.isEmpty())) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if (chunks != null && !chunks.isEmpty()) {
            sb.append("=== Relevant Project & Farming Knowledge / User Memory ===\n");
            for (RetrievedChunk c : chunks) {
                sb.append("[").append(c.scope()).append(" · ").append(c.title()).append("]: ")
                  .append(c.content()).append("\n");
            }
        }
        if (recent != null && !recent.isEmpty()) {
            sb.append("\n=== Recent Conversation History ===\n");
            for (ConversationTurn turn : recent) {
                sb.append(turn.getRole()).append(": ").append(truncate(turn.getContent(), 220)).append("\n");
            }
        }
        return sb.toString().trim();
    }

    private boolean shouldMemorize(String intent, String userText, String reply) {
        if (intent != null && TRIVIAL_INTENTS.contains(intent.toUpperCase(Locale.ROOT))) {
            return false;
        }
        int totalLen = userText.trim().length() + (reply != null ? reply.trim().length() : 0);
        return totalLen >= 15;
    }

    private String normalizeScope(String scope) {
        if (scope == null) return "USER";
        String upper = scope.trim().toUpperCase(Locale.ROOT);
        if ("GLOBAL".equals(upper) || "USER".equals(upper) || "SESSION".equals(upper)) {
            return upper;
        }
        return "USER";
    }

    private String safeIntent(String intent) {
        return (intent == null || intent.isBlank()) ? "UNKNOWN" : intent;
    }

    private String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        if (b != null && !b.isBlank()) return b;
        return null;
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }
}
