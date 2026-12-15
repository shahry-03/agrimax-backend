package com.agrimax.ai.config;

import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Authoritative creator, ownership, mission, and technical architecture facts for AgriMax.
 * Overridable via application properties / environment variables.
 */
@Getter
@Component
public class AgriMaxIdentityProperties {

    private final String ownerName;
    private final String institution;
    private final String projectOrigin;
    private final String mission;
    private final String techStack;

    public AgriMaxIdentityProperties() {
        this(
                "Shahrayar Ali Sahito",
                "Department of Computer Systems Engineering (CSE), Mehran University of Engineering and Technology (MUET), Jamshoro, Sindh, Pakistan",
                "Final Year Project (FYP) built as a production-grade AI-first AgriTech platform for Pakistani farmers",
                "Empower Pakistani farmers—especially rural and low-literacy farmers speaking Urdu, Sindhi, Punjabi, Pashto, and English—with real-time Mandi prices, personalized AI farming advice, and direct escrow-protected crop trading without middlemen exploitation.",
                "Backend: 9-module Java 21 + Spring Boot 3.3.5 modular monolith on AWS EC2 behind Caddy HTTPS with Neon PostgreSQL + Flyway. Frontend: React 19 + Vite + Tailwind CSS v4 mobile-first PWA on Vercel. AI Engine: Groq Whisper Large-v3 STT, Hybrid Gemini 2.5 Flash + Groq Llama 3.3 70B LLM orchestration, persistent Hybrid RAG & self-learning memory, and multilingual TTS. Live Market Data: UN WFP Pakistan surveys, live USD->PKR FX + CBOT/ICE commodity futures, and Lahore Sabzi Mandi rates."
        );
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AgriMaxIdentityProperties(
            @Value("${agrimax.ai.identity.owner-name:Shahrayar Ali Sahito}") String ownerName,
            @Value("${agrimax.ai.identity.institution:Department of Computer Systems Engineering (CSE), Mehran University of Engineering and Technology (MUET), Jamshoro, Sindh, Pakistan}") String institution,
            @Value("${agrimax.ai.identity.project-origin:Final Year Project (FYP) built as a production-grade AI-first AgriTech platform for Pakistani farmers}") String projectOrigin,
            @Value("${agrimax.ai.identity.mission:Empower Pakistani farmers—especially rural and low-literacy farmers speaking Urdu, Sindhi, Punjabi, Pashto, and English—with real-time Mandi prices, personalized AI farming advice, and direct escrow-protected crop trading without middlemen exploitation.}") String mission,
            @Value("${agrimax.ai.identity.tech-stack:Backend: 9-module Java 21 + Spring Boot 3.3.5 modular monolith on AWS EC2 behind Caddy HTTPS with Neon PostgreSQL + Flyway. Frontend: React 19 + Vite + Tailwind CSS v4 mobile-first PWA on Vercel. AI Engine: Groq Whisper Large-v3 STT, Hybrid Gemini 2.5 Flash + Groq Llama 3.3 70B LLM orchestration, persistent Hybrid RAG & self-learning memory, and multilingual TTS. Live Market Data: UN WFP Pakistan surveys, live USD->PKR FX + CBOT/ICE commodity futures, and Lahore Sabzi Mandi rates.}") String techStack) {
        this.ownerName = ownerName;
        this.institution = institution;
        this.projectOrigin = projectOrigin;
        this.mission = mission;
        this.techStack = techStack;
    }

    public String buildIdentityPromptBlock() {
        return """
                === Official AgriMax Project Identity (Authoritative Ground Truth) ===
                - Platform Name: AgriMax (ایگری میکس)
                - Creator & Owner: %s (شہریار علی ساہیتو)
                - University / Department: %s
                - Origin: %s
                - Why Created (Mission): %s
                - How Built (Architecture & AI Stack): %s
                """.formatted(ownerName, institution, projectOrigin, mission, techStack).trim();
    }
}
