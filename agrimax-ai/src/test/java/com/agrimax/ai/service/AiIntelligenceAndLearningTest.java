package com.agrimax.ai.service;

import com.agrimax.ai.config.AgriMaxIdentityProperties;
import com.agrimax.ai.handler.AppHelpHandler;
import com.agrimax.ai.handler.UnknownIntentHandler;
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
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.verifyNoInteractions;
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
                Map.of("raw_text", "How does AgriMax escrow work and who built it?", "language", "en", "sessionId", "s1"),
                null
        );
        assertTrue(creatorResult.messageEn().contains("Shahrayar Ali Sahito"));
        verify(llm).chat(anyString(), anyString(), anyDouble(), anyInt());

        CommandResult menuResult = handler.handle(Map.of("raw_text", "help"), null);
        assertTrue(menuResult.messageEn().contains("I can help you with:"));
    }

    @Test
    void directCreatorQueryReturnsExactTrilingualTeamAndOriginResponses() {
        GeminiChatService chatService = new GeminiChatService(
                llm, new ObjectMapper(), null, new AgriMaxIdentityProperties(), null);

        // 1. English
        String[] enRes = chatService.getHelpResponse("Who created Agrimax?", "s1", null, "en");
        assertEquals(AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_EN, enRes[1]);
        assertEquals(AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_EN, enRes[2]);
        assertTrue(enRes[1].contains("Shahrayar Ali Sahito"));
        assertTrue(enRes[1].contains("Rizwan Ali and Qadeer Shar"));
        assertTrue(enRes[1].contains("Mehran University of Engineering and Technology (MUET)"));

        // 2. Urdu script
        String[] urRes = chatService.getHelpResponse("ایگری میکس کس نے بنایا؟", "s1", null, "ur");
        assertEquals(AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_UR, urRes[0]);
        assertEquals(AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_UR, urRes[2]);
        assertTrue(urRes[0].contains("شہریار علی ساہتو"));
        assertTrue(urRes[0].contains("رضوان علی"));
        assertTrue(urRes[0].contains("قدیر شر"));

        // 3. Roman Urdu + UnknownIntentHandler propagation
        String[] romanRes = chatService.getHelpResponse("Agrimax kis ne banaya?", "s1", null, "ur");
        assertEquals(AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_ROMAN_URDU, romanRes[2]);

        UnknownIntentHandler unknownHandler = new UnknownIntentHandler(chatService);
        CommandResult romanHandlerResult = unknownHandler.handle(
                Map.of("raw_text", "Agrimax kis ne banaya?", "language", "ur", "sessionId", "s1"),
                null
        );
        assertTrue(romanHandlerResult.data() instanceof Map<?, ?>);
        assertEquals(
                AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_ROMAN_URDU,
                ((Map<?, ?>) romanHandlerResult.data()).get("messageLocalized")
        );

        verifyNoInteractions(llm);
    }

    @Test
    void technicalArchitectureQueryStillUsesLlmWithStrictTeamGroundTruth() {
        GeminiChatService chatService = new GeminiChatService(
                llm, new ObjectMapper(), null, new AgriMaxIdentityProperties(), null);
        when(llm.chat(anyString(), anyString(), anyDouble(), anyInt()))
                .thenReturn("{\"urdu\":\"یہ جاوا اسپرنگ بوٹ اور ری ایکٹ سے بنا ہے۔\",\"english\":\"Built with Spring Boot and React.\"}");

        String[] res = chatService.getHelpResponse(
                "How was AgriMax built and what tech stack does it use?", "s1", null, "en");
        assertEquals("Built with Spring Boot and React.", res[1]);

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llm).chat(promptCaptor.capture(), anyString(), anyDouble(), anyInt());
        String systemPrompt = promptCaptor.getValue();
        assertTrue(systemPrompt.contains("Shahrayar Ali Sahito"));
        assertTrue(systemPrompt.contains("Rizwan Ali and Qadeer Shar"));
        assertTrue(systemPrompt.contains("NEVER invent additional developers"));
    }
}
