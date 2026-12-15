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

    public static final String OFFICIAL_CREATOR_RESPONSE_EN = """
            I was primarily developed by Shahrayar Ali Sahito as part of his Final Year Project (FYP) at Mehran University of Engineering and Technology (MUET).

            The project was developed with the support and collaboration of team members Rizwan Ali and Qadeer Shar.

            Shahrayar Ali Sahito led the development of Agrimax, with the goal of making agricultural information more accessible, useful, and easier for farmers through AI-powered technology.

            Together, the team worked to bring Agrimax to life and build a smarter digital solution for the agricultural community.""";

    public static final String OFFICIAL_CREATOR_RESPONSE_UR = """
            مجھے بنیادی طور پر شہریار علی ساہتو (Shahrayar Ali Sahito) نے اپنے فائنل ایئر پروجیکٹ (FYP) کے دوران مہران یونیورسٹی آف انجینئرنگ اینڈ ٹیکنالوجی (MUET) میں تیار کیا۔

            اس پروجیکٹ کی تیاری میں ان کے ٹیم ممبرز رضوان علی (Rizwan Ali) اور قدیر شر (Qadeer Shar) نے بھی بھرپور تعاون کیا۔

            شہریار علی ساہتو نے Agrimax کی تیاری میں بنیادی کردار ادا کیا۔ اس پروجیکٹ کا مقصد مصنوعی ذہانت (AI) کی مدد سے زرعی معلومات کو کسانوں کے لیے زیادہ آسان، قابلِ رسائی اور مفید بنانا ہے۔

            مجموعی طور پر، اس ٹیم نے مل کر Agrimax کو ایک جدید اور ذہین ڈیجیٹل پلیٹ فارم بنانے کے لیے کام کیا، جو زرعی شعبے اور کسانوں کی رہنمائی میں مدد فراہم کرتا ہے۔""";

    public static final String OFFICIAL_CREATOR_RESPONSE_ROMAN_URDU = """
            Mujhe bunyadi taur par Shahrayar Ali Sahito ne apne Final Year Project (FYP) ke dauran Mehran University of Engineering and Technology (MUET) mein tayyar kiya.

            Is project ki tayyari mein un ke team members Rizwan Ali aur Qadeer Shar ne bhi bharpoor taawun kiya.

            Shahrayar Ali Sahito ne Agrimax ki tayyari mein bunyadi kirdar ada kiya. Is project ka maqsad AI technology ki madad se zarai maloomat ko kisanon ke liye zyada asaan, qabil-e-rasai aur mufeed banana hai.

            Majmooi taur par, is team ne mil kar Agrimax ko ek jadeed aur zaheen digital platform banane ke liye kaam kiya, jo zarai shobay aur kisanon ki rehnumai mein madad faraham karta hai.""";

    private final String ownerName;
    private final String teamMembers;
    private final String institution;
    private final String projectOrigin;
    private final String mission;
    private final String techStack;

    public AgriMaxIdentityProperties() {
        this(
                "Shahrayar Ali Sahito",
                "Rizwan Ali and Qadeer Shar",
                "Mehran University of Engineering and Technology (MUET), Jamshoro, Sindh, Pakistan",
                "Final Year Project (FYP) led by Shahrayar Ali Sahito with team members Rizwan Ali and Qadeer Shar at Mehran University of Engineering and Technology (MUET)",
                "Make agricultural information more accessible, useful, and easier for farmers through AI-powered technology, real-time Mandi prices, and direct escrow-protected crop trading.",
                "Backend: 9-module Java 21 + Spring Boot 3.3.5 modular monolith on AWS EC2 behind Caddy HTTPS with Neon PostgreSQL + Flyway. Frontend: React 19 + Vite + Tailwind CSS v4 mobile-first PWA on Vercel. AI Engine: Groq Whisper Large-v3 STT, Hybrid Gemini 2.5 Flash + Groq Llama 3.3 70B LLM orchestration, persistent Hybrid RAG & self-learning memory, and multilingual TTS. Live Market Data: UN WFP Pakistan surveys, live USD->PKR FX + CBOT/ICE commodity futures, and Lahore Sabzi Mandi rates."
        );
    }

    public AgriMaxIdentityProperties(
            String ownerName,
            String institution,
            String projectOrigin,
            String mission,
            String techStack) {
        this(ownerName, "Rizwan Ali and Qadeer Shar", institution, projectOrigin, mission, techStack);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AgriMaxIdentityProperties(
            @Value("${agrimax.ai.identity.owner-name:Shahrayar Ali Sahito}") String ownerName,
            @Value("${agrimax.ai.identity.team-members:Rizwan Ali and Qadeer Shar}") String teamMembers,
            @Value("${agrimax.ai.identity.institution:Mehran University of Engineering and Technology (MUET), Jamshoro, Sindh, Pakistan}") String institution,
            @Value("${agrimax.ai.identity.project-origin:Final Year Project (FYP) led by Shahrayar Ali Sahito with team members Rizwan Ali and Qadeer Shar at Mehran University of Engineering and Technology (MUET)}") String projectOrigin,
            @Value("${agrimax.ai.identity.mission:Make agricultural information more accessible, useful, and easier for farmers through AI-powered technology, real-time Mandi prices, and direct escrow-protected crop trading.}") String mission,
            @Value("${agrimax.ai.identity.tech-stack:Backend: 9-module Java 21 + Spring Boot 3.3.5 modular monolith on AWS EC2 behind Caddy HTTPS with Neon PostgreSQL + Flyway. Frontend: React 19 + Vite + Tailwind CSS v4 mobile-first PWA on Vercel. AI Engine: Groq Whisper Large-v3 STT, Hybrid Gemini 2.5 Flash + Groq Llama 3.3 70B LLM orchestration, persistent Hybrid RAG & self-learning memory, and multilingual TTS. Live Market Data: UN WFP Pakistan surveys, live USD->PKR FX + CBOT/ICE commodity futures, and Lahore Sabzi Mandi rates.}") String techStack) {
        this.ownerName = ownerName;
        this.teamMembers = teamMembers;
        this.institution = institution;
        this.projectOrigin = projectOrigin;
        this.mission = mission;
        this.techStack = techStack;
    }

    public String buildIdentityPromptBlock() {
        return """
                === Official AgriMax Project Identity (Authoritative Ground Truth) ===
                - Platform Name: AgriMax (ایگری میکس)
                - Lead Developer / Primary Creator & Owner: %s (شہریار علی ساہتو)
                - Team Members (Support & Collaboration): %s (رضوان علی اور قدیر شر)
                - University: %s
                - Origin: %s
                - Why Created (Mission): %s
                - How Built (Architecture & AI Stack): %s
                === Strict Identity & Language Rules ===
                - Respond in English if the user asks in English, Urdu script if the user asks in Urdu script, and Roman Urdu if the user asks in Roman Urdu.
                - NEVER change the founders' or team members' names (%s, %s).
                - NEVER invent additional developers, companies, or ownership claims.
                """.formatted(ownerName, teamMembers, institution, projectOrigin, mission, techStack, ownerName, teamMembers).trim();
    }
}
