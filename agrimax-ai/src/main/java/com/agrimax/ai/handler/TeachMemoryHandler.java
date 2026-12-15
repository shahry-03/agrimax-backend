package com.agrimax.ai.handler;

import com.agrimax.ai.rag.service.RagPipelineService;
import com.agrimax.common.voice.CommandHandler;
import com.agrimax.common.voice.CommandResult;
import com.agrimax.identity.entity.User;
import com.agrimax.identity.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Handles TEACH_MEMORY intent — persists explicit user teachings, farm facts,
 * or corrections into long-term RAG memory so AgriMax remembers them across turns.
 */
@Slf4j
@Component
public class TeachMemoryHandler implements CommandHandler {

    private final RagPipelineService ragPipelineService;
    private final UserRepository userRepository;

    @Autowired
    public TeachMemoryHandler(
            RagPipelineService ragPipelineService,
            @Autowired(required = false) UserRepository userRepository) {
        this.ragPipelineService = ragPipelineService;
        this.userRepository = userRepository;
    }

    @Override
    public String supportedIntent() {
        return "TEACH_MEMORY";
    }

    @Override
    public CommandResult handle(Map<String, Object> parameters, UUID userId) {
        String fact = str(parameters.get("fact"));
        String rawText = str(parameters.get("raw_text"));
        String effectiveFact = (fact != null && !fact.isBlank()) ? fact.trim() : (rawText != null ? rawText.trim() : "");

        if (effectiveFact.length() < 4) {
            return CommandResult.fail(
                    "What would you like me to remember?",
                    "آپ مجھ سے کیا یاد رکھنے کو کہنا چاہتے ہیں؟"
            );
        }

        String sessionId = str(parameters.get("sessionId"));
        if (sessionId == null || sessionId.isBlank()) {
            sessionId = userId != null ? userId.toString() : "anonymous";
        }
        String language = str(parameters.getOrDefault("language", "en"));

        String scope = userId != null ? "USER" : "SESSION";
        if (userId != null && userRepository != null && effectiveFact.toLowerCase(Locale.ROOT).contains("global")) {
            boolean isAdmin = userRepository.findById(userId)
                    .map(User::getRole)
                    .map("ADMIN"::equalsIgnoreCase)
                    .orElse(false);
            if (isAdmin) {
                scope = "GLOBAL";
            }
        }

        String title = "User Taught: " + (effectiveFact.length() > 60 ? effectiveFact.substring(0, 60) + "..." : effectiveFact);
        ragPipelineService.saveLearnedFact(
                title,
                effectiveFact,
                scope,
                "LEARNED_FACT",
                userId,
                sessionId,
                language
        );

        log.info("🧠 Saved explicit user teaching (scope={}, userId={}): \"{}\"", scope, userId, effectiveFact);

        String enMsg = "Got it! I will remember that: " + effectiveFact;
        String urMsg = "سمجھ گیا! میں یہ یاد رکھوں گا: " + effectiveFact;
        return CommandResult.ok(enMsg, urMsg, Map.of(
                "learned", true,
                "scope", scope,
                "fact", effectiveFact
        ));
    }

    private String str(Object o) {
        return o == null ? null : o.toString();
    }
}
