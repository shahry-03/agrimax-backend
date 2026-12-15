package com.agrimax.ai.service;

import com.agrimax.ai.config.AgriMaxIdentityProperties;
import com.agrimax.ai.llm.HybridLlmService;
import com.agrimax.ai.rag.dto.RagContext;
import com.agrimax.ai.rag.service.RagPipelineService;
import com.agrimax.catalog.entity.CropPrice;
import com.agrimax.catalog.service.CropService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * High-level AI chat service — delegates to HybridLlmService (Gemini + Groq)
 * enriched with authoritative AgriMax identity, live market rates, and
 * persistent Hybrid RAG + self-learning memory.
 */
@Slf4j
@Service
public class GeminiChatService {

    private final HybridLlmService llm;
    private final ObjectMapper objectMapper;
    private final RagPipelineService ragPipelineService;
    private final AgriMaxIdentityProperties identityProperties;
    private final CropService cropService;

    private static final Pattern URDU_OR_DEVANAGARI_SCRIPT =
            Pattern.compile("[\\u0600-\\u06FF\\u0750-\\u077F\\u0900-\\u097F]");

    private static final Pattern ROMAN_URDU_MARKERS = Pattern.compile(
            "\\b(kisne|kis\\s+ne|banaya|banai|kyun|kyon|kaise|kaisay|kaun|kon|kya|malik|maqsad|"
            + "tumhein|tumhe|mujhe|mera|meri|batao|hai|hain|kiya|karon|karo|tayyar|aur|mein|apko|aapko)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DIRECT_CREATOR_QUERY_PATTERN = Pattern.compile(
            "(who\\s+(created|developed|built|made|owns|is\\s+the\\s+(owner|creator|founder|developer)|is\\s+behind|are\\s+.*?(team|creators|founders|developers))"
            + "|\\b(creator|founder|owner|developer|team\\s+members?)\\b.*\\b(agrimax|you|app|platform)\\b"
            + "|(developed|created|built|made)\\s+you"
            + "|kis\\s*ne\\s*(banaya|banai|develop|tayyar)|banane\\s+wal[ae]|malik\\s+(kaun|kon)|team\\s+(mein|me)\\s+(kaun|kon)|team\\s+members\\s+(kaun|kon)"
            + "|کس\\s+نے\\s+(بنایا|تیار\\s+کیا)|بنانے\\s+وال[اے]|مالک\\s+کون|ٹیم\\s+ممبر|تمہیں\\s+کس\\s+نے\\s+بنایا)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private static final Pattern NON_IDENTITY_TOPIC_PATTERN = Pattern.compile(
            "(how\\s+was|how\\s+it\\s+was\\s+built|tech\\s*stack|architecture|spring\\s*boot|react|database|docker|aws|"
            + "escrow|wallet|price|mandi|keemat|qeemat|rate|wheat|gandum|crop|fasal|fertilizer|khaad|"
            + "remember|yaad\\s+rakho|kaise\\s+banaya|کیسے\\s+بنایا)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private static final String HELP_SYSTEM_PROMPT = """
            You are AgriMax AI, an expert, intelligent assistant created by %s.
            You can answer ALL types of questions accurately:
            1. Questions about AgriMax (who created/owns it, team members, how it was built, why it was created, architecture, escrow, wallet, voice commands) — ALWAYS rely strictly on the Official AgriMax Project Identity and Retrieved Knowledge below. Specifically, %s led the development as his Final Year Project (FYP) at Mehran University of Engineering and Technology (MUET) with the support and collaboration of team members %s. NEVER change the founders' or team members' names, and NEVER invent additional developers, companies, or ownership claims.
            2. Agricultural questions (crops, soil, fertilizer, pests, weather, livestock, irrigation, storage, yield math).
            3. Live Pakistani mandi price comparisons and calculations — use the Live Market Snapshot below whenever prices are mentioned.
            4. General knowledge, science, technology, math, and business questions — answer clearly and helpfully without refusing valid non-harmful questions.
            5. Personal/farm memory — prioritize [LEARNED_FACT] and [USER_CORRECTION] entries and Recent Conversation History so your answers personalize and improve over time.

            Current Date: %s

            %s

            Respond clearly and accurately in natural Urdu (Urdu script preferred for "urdu") AND clear English ("english"). Keep replies concise (2-5 clear sentences).
            Format your response strictly as JSON:
            {"urdu": "Urdu response here", "english": "English response here"}
            """;

    private static final String TIP_SYSTEM_PROMPT = """
            You are an agricultural advisor for Pakistani farmers.
            Generate a single, practical farming tip for today (%s).

            Consider the current season (Pakistan climate) and common crops:
            wheat, rice, corn, cotton, sugarcane, mustard, chickpea, potato, onion, tomato.

            Format as JSON only:
            {
              "titleUr": "Urdu Roman title (short, 5-8 words)",
              "titleEn": "English title (short, 5-8 words)",
              "tipUr": "Tip in Urdu Roman (2-3 sentences)",
              "tipEn": "Tip in English (2-3 sentences)",
              "category": "one of: price|planting|harvest|weather|pest|irrigation|market"
            }
            """.formatted(LocalDate.now());

    @Autowired
    public GeminiChatService(
            HybridLlmService llm,
            ObjectMapper objectMapper,
            @Autowired(required = false) RagPipelineService ragPipelineService,
            @Autowired(required = false) AgriMaxIdentityProperties identityProperties,
            @Autowired(required = false) CropService cropService) {
        this.llm = llm;
        this.objectMapper = objectMapper;
        this.ragPipelineService = ragPipelineService;
        this.identityProperties = identityProperties != null ? identityProperties : new AgriMaxIdentityProperties();
        this.cropService = cropService;
    }

    public GeminiChatService(
            HybridLlmService llm,
            ObjectMapper objectMapper,
            RagPipelineService ragPipelineService) {
        this(llm, objectMapper, ragPipelineService, new AgriMaxIdentityProperties(), null);
    }

    public GeminiChatService(HybridLlmService llm, ObjectMapper objectMapper) {
        this(llm, objectMapper, null, new AgriMaxIdentityProperties(), null);
    }

    // ══════════════════════════════════════════════════════════
    // PUBLIC API
    // ══════════════════════════════════════════════════════════

    public String[] getHelpResponse(String userText, String sessionId) {
        return getHelpResponse(userText, sessionId, null);
    }

    public String[] getHelpResponse(String userText, String sessionId, UUID userId) {
        String[] res = getHelpResponse(userText, sessionId, userId, null);
        return new String[]{res[0], res[1]};
    }

    /**
     * Returns {urdu, english, localized} matching {@code targetLanguage}.
     */
    public String[] getHelpResponse(String userText, String sessionId, UUID userId, String targetLanguage) {
        log.info("Getting RAG-enriched response for: \"{}\" (lang={})", userText, targetLanguage);
        boolean extraLang = isExtraLanguage(targetLanguage);
        boolean romanUrdu = isRomanUrduInput(userText, targetLanguage);
        boolean hasUrduScript = userText != null && URDU_OR_DEVANAGARI_SCRIPT.matcher(userText).find();

        if (!extraLang && isDirectCreatorIdentityQuery(userText)) {
            String localized;
            if (hasUrduScript) {
                localized = AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_UR;
            } else if (romanUrdu) {
                localized = AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_ROMAN_URDU;
            } else {
                localized = AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_EN;
            }
            return new String[]{
                    AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_UR,
                    AgriMaxIdentityProperties.OFFICIAL_CREATOR_RESPONSE_EN,
                    localized
            };
        }

        try {
            RagContext rag = ragPipelineService != null
                    ? ragPipelineService.retrieveContext(userText, userId, sessionId, 8)
                    : RagContext.empty();

            StringBuilder promptBuilder = new StringBuilder(HELP_SYSTEM_PROMPT.formatted(
                    identityProperties.getOwnerName(),
                    identityProperties.getOwnerName(),
                    identityProperties.getTeamMembers(),
                    LocalDate.now().toString(),
                    identityProperties.buildIdentityPromptBlock()
            ));

            String liveMarketSnapshot = buildLiveMarketSnapshot();
            if (!liveMarketSnapshot.isBlank()) {
                promptBuilder.append("\n\n").append(liveMarketSnapshot);
            }

            if (extraLang) {
                promptBuilder.append("\n\nCRITICAL: The user spoke in ").append(describeLanguage(targetLanguage))
                        .append(". Also include a \"localized\" field in your JSON containing your natural reply in ")
                        .append(describeLanguage(targetLanguage)).append(" script: ")
                        .append("{\"urdu\": \"...\", \"english\": \"...\", \"localized\": \"...\"}");
            } else if (romanUrdu) {
                promptBuilder.append("\n\nCRITICAL: The user asked in Roman Urdu (Urdu words written in Latin script). ")
                        .append("Keep \"urdu\" in natural Urdu script and \"english\" in English, and ALSO include a \"localized\" field written in natural Roman Urdu (Latin script, e.g. 'Shahrayar Ali Sahito ne...') matching the user's style: ")
                        .append("{\"urdu\": \"...\", \"english\": \"...\", \"localized\": \"...\"}");
            }
            if (!rag.formattedPromptBlock().isBlank()) {
                promptBuilder.append("\n\n").append(rag.formattedPromptBlock());
            }

            String content = llm.chat(promptBuilder.toString(), userText, 0.5, 1200);
            return parseBilingualResponse(
                    content,
                    targetLanguage,
                    extraLang || romanUrdu,
                    getFallbackUrdu(),
                    getFallbackEnglish()
            );
        } catch (Exception e) {
            log.warn("Help response failed ({}), using template", e.getMessage());
            String ur = getFallbackUrdu();
            String en = getFallbackEnglish();
            String loc = "en".equalsIgnoreCase(targetLanguage) ? en : ur;
            return new String[]{ur, en, loc};
        }
    }

    public Map<String, String> getDailyTip() {
        log.info("Generating daily tip via hybrid LLM");
        try {
            String content = llm.chat(TIP_SYSTEM_PROMPT, "Generate today's farming tip", 0.8, 500);
            JsonNode node = objectMapper.readTree(extractJsonObject(content));
            return Map.of(
                    "titleUr", getTextSafe(node, "titleUr", "آج کی زرعی ٹپ"),
                    "titleEn", getTextSafe(node, "titleEn", "Today's Farming Tip"),
                    "tipUr", getTextSafe(node, "tipUr", "اپنی فصل کی دیکھ بھال کریں"),
                    "tipEn", getTextSafe(node, "tipEn", "Take good care of your crops"),
                    "category", getTextSafe(node, "category", "market")
            );
        } catch (Exception e) {
            log.warn("Daily tip failed ({}), using template", e.getMessage());
            return getFallbackTip();
        }
    }

    public String[] getFarmingAdvice(String userQuery, String cropName, Map<String, Object> context) {
        return getFarmingAdvice(userQuery, cropName, context, null, null);
    }

    public String[] getFarmingAdvice(
            String userQuery,
            String cropName,
            Map<String, Object> context,
            UUID userId,
            String sessionId) {
        String[] res = getFarmingAdvice(userQuery, cropName, context, userId, sessionId, null);
        return new String[]{res[0], res[1]};
    }

    /**
     * Returns {urdu, english, localized} tailored to {@code targetLanguage}.
     */
    public String[] getFarmingAdvice(
            String userQuery,
            String cropName,
            Map<String, Object> context,
            UUID userId,
            String sessionId,
            String targetLanguage) {
        log.info("Getting farming advice | crop={} | lang={} | contextKeys={}", cropName, targetLanguage, context.keySet());

        StringBuilder contextStr = new StringBuilder();
        context.forEach((k, v) -> contextStr.append("- ").append(k).append(": ").append(v).append("\n"));

        String ragQuery = userQuery + (cropName != null && !cropName.isBlank() ? " " + cropName : "");
        RagContext rag = ragPipelineService != null
                ? ragPipelineService.retrieveContext(ragQuery, userId, sessionId, 8)
                : RagContext.empty();

        if (!rag.sourceTitles().isEmpty()) {
            context.put("ragSources", rag.sourceTitles());
        }

        StringBuilder ragSection = new StringBuilder();
        String liveMarketSnapshot = buildLiveMarketSnapshot();
        if (!liveMarketSnapshot.isBlank()) {
            ragSection.append("\n\n").append(liveMarketSnapshot);
        }
        if (!rag.formattedPromptBlock().isBlank()) {
            ragSection.append("\n\n").append(rag.formattedPromptBlock());
        }

        boolean extraLang = isExtraLanguage(targetLanguage);
        String localizedRule = extraLang
                ? "\n                8. Also include a \"localized\" field with your advice written naturally in " + describeLanguage(targetLanguage) + " script"
                : "";
        String localizedJsonField = extraLang
                ? "\n                  \"localized\": \"Advice in " + describeLanguage(targetLanguage) + " (2-3 sentences)\","
                : "";

        String systemPrompt = """
                You are an experienced agricultural advisor for Pakistani farmers with 20+ years
                of experience (part of AgriMax by %s). You provide PRACTICAL, ACTIONABLE advice in simple language.

                === Farmer's Context ===
                %s%s

                === Response Guidelines ===
                1. Give SPECIFIC advice, not generic tips
                2. Mention current prices if available in context or Live Market Snapshot
                3. Consider the current season (%s) and any remembered user/project context or corrections
                4. Recommend concrete actions (e.g., "wait 2 weeks", "sell now", "irrigate daily")
                5. Warn about common risks (weather, pests, price drops)
                6. Keep response concise (2-4 sentences, farmer-friendly)
                7. If Urdu requested, write natural Urdu script (not Devanagari)%s

                === Response Format (JSON only) ===
                {%s
                  "urdu": "Urdu advice (2-4 sentences)",
                  "english": "English advice (2-4 sentences)",
                  "confidence": 0.0-1.0,
                  "actionable": true
                }
                """.formatted(
                identityProperties.getOwnerName(),
                contextStr.toString(),
                ragSection.toString(),
                context.getOrDefault("season", "unknown"),
                localizedRule,
                localizedJsonField
        );

        try {
            String content = llm.chat(systemPrompt, userQuery, 0.5, 1200);
            return parseBilingualResponse(
                    content,
                    targetLanguage,
                    extraLang,
                    getFallbackAdviceUrdu(),
                    getFallbackAdviceEnglish()
            );
        } catch (Exception e) {
            log.warn("Farming advice failed ({}), using template", e.getMessage());
            String ur = getFallbackAdviceUrdu();
            String en = getFallbackAdviceEnglish();
            String loc = "en".equalsIgnoreCase(targetLanguage) ? en : ur;
            return new String[]{ur, en, loc};
        }
    }

    String[] parseBilingualResponse(
            String rawContent,
            String targetLanguage,
            boolean extraLang,
            String fallbackUrdu,
            String fallbackEnglish) {
        if (rawContent == null || rawContent.isBlank()) {
            String loc = "en".equalsIgnoreCase(targetLanguage) ? fallbackEnglish : fallbackUrdu;
            return new String[]{fallbackUrdu, fallbackEnglish, loc};
        }

        String extracted = extractJsonObject(rawContent);
        try {
            JsonNode node = objectMapper.readTree(extracted);
            if (node != null && node.isObject() && (node.has("urdu") || node.has("english"))) {
                String urdu = getTextSafe(node, "urdu", fallbackUrdu);
                String english = getTextSafe(node, "english", fallbackEnglish);
                String localized = extraLang && node.has("localized") && !node.get("localized").asText("").isBlank()
                        ? node.get("localized").asText()
                        : ("en".equalsIgnoreCase(targetLanguage) ? english : urdu);
                return new String[]{urdu, english, localized};
            }
        } catch (Exception ignored) {
            // Fall through to plain-text recovery if LLM wrapped prose outside JSON
        }

        String cleanedPlain = rawContent.replaceAll("```[a-zA-Z]*\\s*", "").replaceAll("```\\s*", "").trim();
        if (!cleanedPlain.isBlank() && !cleanedPlain.startsWith("{")) {
            return new String[]{cleanedPlain, cleanedPlain, cleanedPlain};
        }

        String loc = "en".equalsIgnoreCase(targetLanguage) ? fallbackEnglish : fallbackUrdu;
        return new String[]{fallbackUrdu, fallbackEnglish, loc};
    }

    private String extractJsonObject(String raw) {
        String cleaned = raw.replaceAll("```json\\s*", "").replaceAll("```\\s*", "").trim();
        int first = cleaned.indexOf('{');
        int last = cleaned.lastIndexOf('}');
        if (first >= 0 && last > first) {
            return cleaned.substring(first, last + 1);
        }
        return cleaned;
    }

    private String buildLiveMarketSnapshot() {
        if (cropService == null) {
            return "";
        }
        try {
            List<CropPrice> prices = cropService.getLatestPricesForAllCrops();
            if (prices == null || prices.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder("=== Live AgriMax Market Snapshot (Real-Time PKR Rates) ===\n");
            int limit = Math.min(prices.size(), 12);
            for (int i = 0; i < limit; i++) {
                CropPrice p = prices.get(i);
                if (p.getCrop() == null || p.getAvgPrice() == null) continue;
                sb.append("- ").append(p.getCrop().getNameEn())
                  .append(": Avg PKR ").append(p.getAvgPrice())
                  .append("/").append(p.getCrop().getUnit() != null ? p.getCrop().getUnit() : "kg");
                if (p.getMinPrice() != null && p.getMaxPrice() != null) {
                    sb.append(" (range ").append(p.getMinPrice()).append("-").append(p.getMaxPrice()).append(")");
                }
                if (p.getChangePercent() != null) {
                    sb.append(" [").append(p.getChangePercent()).append("%]");
                }
                if (p.getMarketName() != null) {
                    sb.append(" · ").append(p.getMarketName());
                }
                sb.append("\n");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            log.debug("Could not build live market snapshot: {}", e.getMessage());
            return "";
        }
    }

    boolean isRomanUrduInput(String userText, String targetLanguage) {
        if (userText == null || userText.isBlank()) {
            return false;
        }
        if (URDU_OR_DEVANAGARI_SCRIPT.matcher(userText).find()) {
            return false;
        }
        return "ur".equalsIgnoreCase(targetLanguage) || ROMAN_URDU_MARKERS.matcher(userText).find();
    }

    boolean isDirectCreatorIdentityQuery(String userText) {
        if (userText == null || userText.isBlank()) {
            return false;
        }
        String trimmed = userText.trim();
        if (NON_IDENTITY_TOPIC_PATTERN.matcher(trimmed).find()) {
            return false;
        }
        return DIRECT_CREATOR_QUERY_PATTERN.matcher(trimmed).find();
    }

    public static boolean shouldUseLocalized(String[] response, String targetLanguage) {
        if (response == null || response.length < 3 || response[2] == null || response[2].isBlank()) {
            return false;
        }
        boolean nonEnUr = !"en".equalsIgnoreCase(targetLanguage) && !"ur".equalsIgnoreCase(targetLanguage);
        boolean distinctLocalized = !response[2].equals(response[0]) && !response[2].equals(response[1]);
        return nonEnUr || distinctLocalized;
    }

    private boolean isExtraLanguage(String targetLanguage) {
        if (targetLanguage == null || targetLanguage.isBlank()) return false;
        String lower = targetLanguage.trim().toLowerCase(Locale.ROOT);
        return !"en".equals(lower) && !"ur".equals(lower);
    }

    private String describeLanguage(String code) {
        if (code == null) return "English";
        return switch (code.trim().toLowerCase()) {
            case "sd" -> "Sindhi (سنڌي)";
            case "pa" -> "Punjabi (Shahmukhi)";
            case "ps" -> "Pashto (پښتو)";
            case "ur" -> "Urdu (اردو)";
            default -> "English";
        };
    }

    // ══════════════════════════════════════════════════════════
    // TEMPLATE FALLBACKS (last resort — always available)
    // ══════════════════════════════════════════════════════════

    private String getFallbackUrdu() {
        return "یہ سمجھ نہیں آیا۔ پوچھ سکتے ہیں: 'گندم کی قیمت'، 'فصل بیچنی ہے'، یا 'والیٹ دکھاؤ'";
    }

    private String getFallbackEnglish() {
        return "I didn't understand that. Try asking: 'wheat price', 'sell my crop', or 'show wallet'";
    }

    private Map<String, String> getFallbackTip() {
        return Map.of(
                "titleUr", "گندم کی قیمت",
                "titleEn", "Wheat Market Update",
                "tipUr", "اس ہفتے گندم کی مانگ زیادہ ہے۔ اچھی قیمت مل سکتی ہے۔",
                "tipEn", "Wheat demand is high this week. You may get a good price.",
                "category", "market"
        );
    }

    private String getFallbackAdviceUrdu() {
        return "آپ کی فصل کے لیے موجودہ مارکیٹ ریٹ اور موسم کو مدنظر رکھتے ہوئے، " +
               "مقامی منڈی میں تازہ قیمتیں چیک کریں اور مناسب وقت پر فروخت کریں۔";
    }

    private String getFallbackAdviceEnglish() {
        return "Considering current market rates and season, check your local mandi " +
               "for fresh prices and sell at the right time.";
    }

    private String getTextSafe(JsonNode node, String field, String fallback) {
        return node.has(field) ? node.get(field).asText(fallback) : fallback;
    }
}