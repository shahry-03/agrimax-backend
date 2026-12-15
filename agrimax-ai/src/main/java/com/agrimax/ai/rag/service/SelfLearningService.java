package com.agrimax.ai.rag.service;

import com.agrimax.ai.llm.HybridLlmService;
import com.agrimax.ai.rag.dto.ConversationRecordedEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Asynchronous background learner that distills durable farmer/user facts,
 * farm details, and explicit teachings from conversations into long-term RAG memory.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SelfLearningService {

    private static final List<String> LEARNING_CUES = List.of(
            "my ", "i am ", "i grow", "i live", "remember", "note that", "don't forget",
            "actually", "mera", "meri", "mere", "main ", "yaad rakho", "yaad rakhna",
            "میرا", "میری", "میرے", "میں ", "یاد رکھو", "یاد رکھنا", "acre", "ekad",
            "bigha", "district", "tehsil", "village", "chak", "farm"
    );

    private static final String EXTRACTION_PROMPT = """
            You are a memory distillation module for AgriMax AI.
            Extract 0 to 2 durable, reusable factual statements about the user, their farm,
            location, crop preferences, or explicit teachings from this single user message.
            Ignore greetings, one-off price lookups, and navigation commands.

            Respond strictly in valid JSON:
            {"facts": ["concise third-person or factual statement", ...]}
            If there are no durable facts to save, return {"facts": []}.
            """;

    private final HybridLlmService llm;
    private final RagPipelineService ragPipelineService;
    private final ObjectMapper objectMapper;

    @Async
    @EventListener
    public void onConversationRecorded(ConversationRecordedEvent event) {
        if (event == null) return;
        distillAndLearnAsync(
                event.userText(),
                event.assistantReply(),
                event.userId(),
                event.sessionId(),
                event.language()
        );
    }

    public void distillAndLearnAsync(
            String userText,
            String assistantReply,
            UUID userId,
            String sessionId,
            String language) {
        if (userText == null || userText.isBlank() || userText.trim().length() < 18) {
            return;
        }
        if (!hasLearningCue(userText)) {
            return;
        }

        try {
            String raw = llm.chat(EXTRACTION_PROMPT, userText.trim(), 0.1, 300);
            String cleaned = extractJsonObject(raw);
            JsonNode root = objectMapper.readTree(cleaned);
            JsonNode factsNode = root.path("facts");
            if (!factsNode.isArray() || factsNode.isEmpty()) {
                return;
            }

            int saved = 0;
            for (JsonNode item : factsNode) {
                if (saved >= 2) break;
                String fact = item.asText("").trim();
                if (fact.length() < 8) continue;

                String scope = userId != null ? "USER" : "SESSION";
                String title = "Learned Fact: " + (fact.length() > 60 ? fact.substring(0, 60) + "..." : fact);
                ragPipelineService.saveLearnedFact(
                        title,
                        fact,
                        scope,
                        "LEARNED_FACT",
                        userId,
                        sessionId,
                        language
                );
                saved++;
            }
            if (saved > 0) {
                log.info("🧠 [SelfLearning] Distilled {} durable fact(s) into memory", saved);
            }
        } catch (Exception e) {
            log.debug("[SelfLearning] Skipped background distillation: {}", e.getMessage());
        }
    }

    boolean hasLearningCue(String text) {
        String lower = " " + text.toLowerCase(Locale.ROOT) + " ";
        for (String cue : LEARNING_CUES) {
            if (lower.contains(cue)) {
                return true;
            }
        }
        return false;
    }

    private String extractJsonObject(String raw) {
        if (raw == null) return "{}";
        String cleaned = raw.replaceAll("```json\\s*", "").replaceAll("```\\s*", "").trim();
        int first = cleaned.indexOf('{');
        int last = cleaned.lastIndexOf('}');
        if (first >= 0 && last > first) {
            return cleaned.substring(first, last + 1);
        }
        return cleaned;
    }
}
