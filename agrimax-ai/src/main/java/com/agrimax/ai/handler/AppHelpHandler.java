package com.agrimax.ai.handler;

import com.agrimax.ai.service.GeminiChatService;
import com.agrimax.common.voice.CommandHandler;
import com.agrimax.common.voice.CommandResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Handles HELP intent — delegates substantive questions (creator, architecture, mission,
 * or specific platform questions) to RAG-grounded {@link GeminiChatService} while returning
 * the concise capabilities menu for generic "help" / "madad" requests.
 */
@Slf4j
@Component
public class AppHelpHandler implements CommandHandler {

    private static final Set<String> GENERIC_HELP_PHRASES = Set.of(
            "help", "madad", "commands", "what can you do", "kya kar sakte ho",
            "kya kar sakte hain", "help me", "madad karo", "مدد", "مدد کریں"
    );

    private final GeminiChatService geminiChatService;

    public AppHelpHandler() {
        this.geminiChatService = null;
    }

    @Autowired
    public AppHelpHandler(@Autowired(required = false) GeminiChatService geminiChatService) {
        this.geminiChatService = geminiChatService;
    }

    @Override
    public String supportedIntent() {
        return "HELP";
    }

    @Override
    public CommandResult handle(Map<String, Object> parameters, UUID userId) {
        String rawText = str(parameters.get("raw_text"));
        String normalized = rawText != null ? rawText.trim().toLowerCase(Locale.ROOT) : "";

        if (geminiChatService != null && !normalized.isBlank() && !isGenericHelpOnly(normalized)) {
            String targetLanguage = str(parameters.getOrDefault("language", "en"));
            String sessionId = str(parameters.get("sessionId"));
            if (sessionId == null || sessionId.isBlank()) {
                sessionId = userId != null ? userId.toString() : "anonymous";
            }

            log.info("Delegating substantive HELP query to RAG-grounded GeminiChatService: \"{}\"", rawText);
            String[] response = geminiChatService.getHelpResponse(rawText, sessionId, userId, targetLanguage);
            if (response.length >= 3 && response[2] != null && !response[2].isBlank()
                    && !"en".equalsIgnoreCase(targetLanguage) && !"ur".equalsIgnoreCase(targetLanguage)) {
                return CommandResult.ok(
                        response[1],
                        response[0],
                        Map.of("messageLocalized", response[2], "language", targetLanguage)
                );
            }
            return CommandResult.ok(response[1], response[0]);
        }

        String enHelp = """
                I can help you with:
                • Check crop prices — say "wheat price"
                • Sell crops — say "sell 50 kg wheat for 3000"
                • View wallet — say "my wallet"
                • View transactions — say "my payments"
                • Login — say "login with 03001234567"
                • Navigate — say "open market" or "go to wallet"
                """;

        String urHelp = """
                میں یہ کام کر سکتا ہوں:
                • فصل کی قیمت — کہیں "گندم کی قیمت"
                • فصل بیچیں — کہیں "50 کلو گندم 3000 میں بیچنی ہے"
                • والٹ دیکھیں — کہیں "میرا والٹ"
                • لین دین — کہیں "میرے پیمنٹس"
                • لاگ ان — کہیں "لاگ ان 03001234567"
                • صفحہ کھولیں — کہیں "مارکیٹ کھولو"
                """;

        return CommandResult.ok(
                enHelp,
                urHelp,
                Map.of("capabilities", List.of(
                        "GET_CROP_PRICE", "CREATE_SELL_POST",
                        "VIEW_WALLET", "VIEW_PAYMENTS",
                        "LOGIN", "VERIFY_OTP", "NAVIGATE", "TEACH_MEMORY"
                ))
        );
    }

    private boolean isGenericHelpOnly(String normalized) {
        String stripped = normalized.replaceAll("[?.!؟]+$", "").trim();
        return GENERIC_HELP_PHRASES.contains(stripped);
    }

    private String str(Object o) {
        return o == null ? null : o.toString();
    }
}