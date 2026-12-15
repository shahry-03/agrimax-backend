package com.agrimax.ai.service;

import com.agrimax.ai.config.AgriMaxIdentityProperties;
import com.agrimax.ai.handler.AppHelpHandler;
import com.agrimax.ai.llm.HybridLlmService;
import com.agrimax.ai.rag.dto.RagContext;
import com.agrimax.ai.rag.entity.KnowledgeDocument;
import com.agrimax.ai.rag.repository.ConversationTurnRepository;
import com.agrimax.ai.rag.repository.KnowledgeDocumentRepository;
import com.agrimax.ai.rag.service.EmbeddingService;
import com.agrimax.ai.rag.service.RagPipelineService;
import com.agrimax.ai.rag.service.TextChunker;
import com.agrimax.common.voice.CommandResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiIntelligenceAndLearningTest {

    @Mock
    private KnowledgeDocumentRepository docRepo;

    @Mock
    private ConversationTurnRepository turnRepo;

    @Mock
    private HybridLlmService llm;

    @Test
    void crossLingualQueryExpansionFindsCreatorDocFromRomanUrduAndUrduAndBoostsCorrections() {
        ObjectMapper mapper = new ObjectMapper();
        EmbeddingService embeddingService = new EmbeddingService("", "", "gemini-embedding-001", false, mapper);
        RagPipelineService rag = new RagPipelineService(
                docRepo, turnRepo, new TextChunker(), embeddingService,
                true, 600, 100, 5, 10, 0.08
        );

        KnowledgeDocument creatorDoc = KnowledgeDocument.builder()
                .id(UUID.randomUUID())
                .scope("GLOBAL")
                .sourceType("PLATFORM_DOC")
                .title("AgriMax Creator & Owner")
                .content("AgriMax was created and owned by Shahrayar Ali Sahito at MUET Jamshoro CSE.")
                .embeddingModel(EmbeddingService.LOCAL_MODEL)
                .embeddingJson(embeddingService.toJson(embeddingService.localHashEmbed(
                        "AgriMax Creator & Owner AgriMax was created and owned by Shahrayar Ali Sahito at MUET Jamshoro CSE.").values()))
                .createdAt(Instant.now())
                .build();

        KnowledgeDocument oldMemory = KnowledgeDocument.builder()
                .id(UUID.randomUUID())
                .scope("USER")
                .sourceType("CONVERSATION_MEMORY")
                .title("Memory: wheat rate")
                .content("User asked about Shahrayar or wheat rate earlier.")
                .embeddingModel(EmbeddingService.LOCAL_MODEL)
                .embeddingJson(embeddingService.toJson(embeddingService.localHashEmbed(
                        "Memory: wheat rate User asked about Shahrayar or wheat rate earlier.").values()))
                .createdAt(Instant.now())
                .build();

        KnowledgeDocument correctionDoc = KnowledgeDocument.builder()
                .id(UUID.randomUUID())
                .scope("USER")
                .sourceType("USER_CORRECTION")
                .title("Correction: owner info")
                .content("Owner creator is Shahrayar Ali Sahito from MUET Jamshoro.")
                .embeddingModel(EmbeddingService.LOCAL_MODEL)
                .embeddingJson(embeddingService.toJson(embeddingService.localHashEmbed(
                        "Correction: owner info Owner creator is Shahrayar Ali Sahito from MUET Jamshoro.").values()))
                .createdAt(Instant.now())
                .build();

        when(turnRepo.findTop20BySessionIdOrderByCreatedAtDesc(anyString())).thenReturn(List.of());
        when(docRepo.findAccessibleCandidates(any(), any(), any())).thenReturn(List.of(oldMemory, creatorDoc, correctionDoc));

        RagContext ctx = rag.retrieveContext("AgriMax kisne banaya aur malik kaun hai?", null, "s1", 5);
        assertFalse(ctx.chunks().isEmpty());
        assertEquals("USER_CORRECTION", ctx.chunks().get(0).sourceType());
        assertTrue(ctx.formattedPromptBlock().contains("Shahrayar Ali Sahito"));
    }

    @Test
    void parseBilingualResponseHandlesProseWrappedJsonAndPlainTextFallback() {
        GeminiChatService chatService = new GeminiChatService(llm, new ObjectMapper());

        String[] proseWrapped = chatService.parseBilingualResponse(
                "Sure! Here is the answer:\n```json\n{\"urdu\": \"بانی شہریار علی ساہیتو ہیں\", \"english\": \"Created by Shahrayar Ali Sahito.\"}\n```",
                "en", false, "fallbackUr", "fallbackEn");
        assertEquals("بانی شہریار علی ساہیتو ہیں", proseWrapped[0]);
        assertEquals("Created by Shahrayar Ali Sahito.", proseWrapped[1]);

        String[] plainText = chatService.parseBilingualResponse(
                "AgriMax was built by Shahrayar Ali Sahito using Spring Boot and React.",
                "en", false, "fallbackUr", "fallbackEn");
        assertTrue(plainText[1].contains("Shahrayar Ali Sahito"));
    }

    @Test
    void appHelpHandlerDelegatesSubstantiveCreatorQuestionsToGeminiChatService() {
        ObjectMapper mapper = new ObjectMapper();
        GeminiChatService chatService = new GeminiChatService(
                llm, mapper, null, new AgriMaxIdentityProperties(), null);
        when(llm.chat(anyString(), anyString(), anyDouble(), anyInt()))
                .thenReturn("{\"urdu\":\"ایگری میکس کو شہریار علی ساہیتو نے بنایا ہے۔\",\"english\":\"AgriMax was created by Shahrayar Ali Sahito.\"}");

        AppHelpHandler handler = new AppHelpHandler(chatService);

        CommandResult creatorResult = handler.handle(
                Map.of("raw_text", "Who created AgriMax and why?", "language", "en", "sessionId", "s1"),
                null
        );
        assertTrue(creatorResult.messageEn().contains("Shahrayar Ali Sahito"));
        verify(llm).chat(anyString(), anyString(), anyDouble(), anyInt());

        CommandResult menuResult = handler.handle(Map.of("raw_text", "help"), null);
        assertTrue(menuResult.messageEn().contains("I can help you with:"));
    }
}
