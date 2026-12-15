package com.agrimax.ai.rag.service;

import com.agrimax.ai.config.AgriMaxIdentityProperties;
import com.agrimax.ai.rag.entity.KnowledgeDocument;
import com.agrimax.ai.rag.repository.KnowledgeDocumentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Seeds foundational AgriMax platform documentation, creator/ownership identity,
 * architecture details, and Pakistani farming guides into the GLOBAL RAG knowledge base.
 * Uses per-title versioned seeding so new knowledge versions upgrade idempotently.
 */
@Slf4j
@Component
public class RagKnowledgeSeeder implements ApplicationRunner {

    static final String SEED_VERSION = "v3";

    private final RagPipelineService ragPipelineService;
    private final KnowledgeDocumentRepository docRepo;
    private final AgriMaxIdentityProperties identityProperties;
    private final TransactionTemplate transactionTemplate;

    public RagKnowledgeSeeder(
            RagPipelineService ragPipelineService,
            KnowledgeDocumentRepository docRepo) {
        this(ragPipelineService, docRepo, new AgriMaxIdentityProperties(), null);
    }

    @Autowired
    public RagKnowledgeSeeder(
            RagPipelineService ragPipelineService,
            KnowledgeDocumentRepository docRepo,
            AgriMaxIdentityProperties identityProperties,
            TransactionTemplate transactionTemplate) {
        this.ragPipelineService = ragPipelineService;
        this.docRepo = docRepo;
        this.identityProperties = identityProperties != null ? identityProperties : new AgriMaxIdentityProperties();
        this.transactionTemplate = transactionTemplate;
    }

    private record SeedDoc(String title, String sourceType, String content) {}

    private List<SeedDoc> buildSeedDocs() {
        String owner = identityProperties.getOwnerName();
        String team = identityProperties.getTeamMembers();
        String institution = identityProperties.getInstitution();
        String origin = identityProperties.getProjectOrigin();
        String mission = identityProperties.getMission();
        String techStack = identityProperties.getTechStack();

        List<SeedDoc> docs = new ArrayList<>();
        docs.add(new SeedDoc(
                "AgriMax Creator, Owner & Origin (Who Created AgriMax)",
                "PLATFORM_DOC",
                "AgriMax was primarily developed by " + owner + " (شہریار علی ساہتو) as part of his Final Year Project (FYP) at "
                + institution + ", with the support and collaboration of team members " + team + " (رضوان علی اور قدیر شر). "
                + owner + " led the development of AgriMax to make agricultural information more accessible, useful, and easier for farmers through AI-powered technology. "
                + "Project origin: " + origin + ". "
                + "Roman Urdu keywords: Agrimax kis ne banaya, kisne banaya, malik kon hai, team members Shahrayar Ali Sahito, Rizwan Ali, Qadeer Shar, MUET, FYP. "
                + "Urdu: مجھے بنیادی طور پر شہریار علی ساہتو (Shahrayar Ali Sahito) نے اپنے فائنل ایئر پروجیکٹ (FYP) کے دوران مہران یونیورسٹی آف انجینئرنگ اینڈ ٹیکنالوجی (MUET) میں تیار کیا، اور اس میں ٹیم ممبرز رضوان علی (Rizwan Ali) اور قدیر شر (Qadeer Shar) نے تعاون کیا۔ "
                + "Never invent additional developers or change the founders' or team members' names."
        ));
        docs.add(new SeedDoc(
                "How AgriMax Was Built (Technical Architecture & AI Stack)",
                "PLATFORM_DOC",
                "How was AgriMax built (ایگری میکس کیسے بنایا گیا)? " + techStack + " "
                + "The backend uses a 9-module Maven architecture (agrimax-app, agrimax-common, agrimax-identity, agrimax-catalog, agrimax-marketplace, agrimax-fintech, agrimax-notification, agrimax-ai) "
                + "engineered for high concurrency with Bucket4j rate limiting, HikariCP connection pooling, and real-time voice WebSockets."
        ));
        docs.add(new SeedDoc(
                "Why AgriMax Was Created (Mission & Farmer Impact)",
                "PLATFORM_DOC",
                "Why was AgriMax created (ایگری میکس کیوں بنایا گیا / اس کا مقصد کیا ہے)? " + mission + " "
                + "Most Pakistani farmers struggle with complex English apps, opaque middlemen (arhti) pricing, and payment risk. "
                + "AgriMax lets farmers simply speak on a mobile phone in Urdu, Sindhi, Punjabi, Pashto, or English to check verified mandi rates, get RAG-grounded farming advice, and complete direct escrow-protected trades."
        ));
        docs.addAll(List.of(
                new SeedDoc(
                        "AgriMax Platform Overview & Multi-Role System",
                        "PLATFORM_DOC",
                        "AgriMax is an AI-first agricultural trading platform for Pakistan supporting four roles: FARMER, BUYER, ADMIN, and DELIVERY. "
                        + "Farmers authenticate using their Pakistani phone number (03XX) and a 6-digit SMS OTP, and primarily sell crops or check mandi rates via Urdu or English voice commands. "
                        + "Buyers and Admins register and sign in with email and password, supporting email verification, password reset, and optional TOTP two-factor authentication (2FA) with backup codes."
                ),
                new SeedDoc(
                        "AgriMax Marketplace, Bidding & 6-State Hardened Escrow",
                        "PLATFORM_DOC",
                        "Farmers list produce in the Marketplace as SellPosts specifying crop, quantity, unit (kg or maund), asking price, and location. "
                        + "Buyers place competitive bids on active listings. When a farmer accepts a bid, a Deal is created and funds are debited from the buyer's wallet into Escrow (status HELD) with a 72-hour dispatch SLA. "
                        + "The farmer or delivery partner marks the order dispatched, generating a 6-digit Delivery OTP. Upon physical delivery, the buyer enters the 6-digit Delivery OTP to verify delivery and release escrow funds to the farmer's wallet (status RELEASED). "
                        + "If either party opens a dispute, escrow moves to DISPUTED and auto-refund is frozen until an Admin arbitrates to release funds to the seller or refund the buyer."
                ),
                new SeedDoc(
                        "AgriMax Digital Wallet, Payments & Voice PIN Security",
                        "PLATFORM_DOC",
                        "Every verified AgriMax user gets a PKR digital wallet recording CREDIT, DEBIT, ESCROW_HOLD, and ESCROW_RELEASE ledger transactions with idempotency keys and optimistic locking. "
                        + "Buyers can top up via JazzCash, EasyPaisa, or Raast gateway webhooks. Sensitive financial voice actions such as accepting a bid, releasing escrow, or completing a deal require spoken 4-digit Voice PIN confirmation or explicit verbal confirmation."
                ),
                new SeedDoc(
                        "Wheat (Gandum) Cultivation & Fertilizer Guide for Pakistan",
                        "AGRI_GUIDE",
                        "In Pakistan, wheat (gandum) is the primary Rabi crop sown from November to mid-December and harvested from April to May. "
                        + "Recommended fertilizer practice includes applying DAP and potash at sowing time, followed by urea split across first irrigation (crown root initiation, 20-25 days after sowing) and tillering. "
                        + "Watch for yellow/brown rust during humid February-March weather and harvest when grain moisture drops below 12-14% to avoid post-harvest spoilage and fetch top mandi prices."
                ),
                new SeedDoc(
                        "Rice (Chawal / Basmati) Cultivation & Irrigation Guide",
                        "AGRI_GUIDE",
                        "Rice (chawal, especially Super Basmati and Kainat in Punjab) is a Kharif crop transplanted in June-July and harvested in October-November. "
                        + "Maintain 2-3 inches of standing water during vegetative growth and drain fields 10-15 days before harvesting for uniform ripening. "
                        + "Monitor for stem borer, leaf folder, and bacterial leaf blight; avoid excessive nitrogen late in the season."
                ),
                new SeedDoc(
                        "Cotton (Kapas) & Sugarcane (Ganna) Crop Protection",
                        "AGRI_GUIDE",
                        "Cotton (kapas) is sown April-May in Punjab and Sindh. Scout weekly for whitefly, jassid, pink bollworm, and CLCuV; irrigate carefully during boll formation without waterlogging. "
                        + "Sugarcane (ganna) requires deep ploughing, balanced NPK, earthing-up to prevent lodging, and red-rot resistant varieties."
                ),
                new SeedDoc(
                        "Mandi Pricing Strategy & Post-Harvest Storage Tips",
                        "MARKET_GUIDE",
                        "Before listing crops on AgriMax Marketplace, farmers should compare min, max, and average daily mandi rates across Lahore, Multan, Faisalabad, Gujranwala, and Karachi mandis. "
                        + "Clean and grade produce (removing moisture and impurities) to secure higher buyer bids, and store grain in dry, ventilated bags off the floor if holding for post-harvest price recovery."
                ),
                new SeedDoc(
                        "AgriMax Voice Assistant Commands Guide (Urdu & English)",
                        "PLATFORM_DOC",
                        "Users can speak in Urdu, Roman Urdu, Sindhi, Punjabi, Pashto, or English to AgriMax Voice Assistant: ask for live crop prices ('gehu ki keemat kya hai' / 'wheat price'), create sell posts ('50 kilo chawal 4000 mein bechna hai'), "
                        + "check wallet balance ('mera wallet dikhao'), teach AgriMax facts ('remember that I grow wheat in Multan'), get tailored crop advice ('kapas ke liye khad ka mashwara'), view notifications or deals, and navigate pages ('market kholo', 'wallet kholo')."
                )
        ));
        return docs;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!ragPipelineService.isEnabled()) {
            return;
        }
        try {
            int seededCount = 0;
            for (SeedDoc doc : buildSeedDocs()) {
                List<KnowledgeDocument> existingDocs = docRepo.findByScopeAndTitle("GLOBAL", doc.title());
                boolean upToDate = !existingDocs.isEmpty() && existingDocs.stream().allMatch(d ->
                        d.getMetadata() != null && SEED_VERSION.equals(String.valueOf(d.getMetadata().get("seedVersion"))));
                if (upToDate) {
                    continue;
                }

                if (!existingDocs.isEmpty()) {
                    if (transactionTemplate != null) {
                        transactionTemplate.executeWithoutResult(status ->
                                docRepo.deleteByScopeAndTitle("GLOBAL", doc.title()));
                    } else {
                        docRepo.deleteByScopeAndTitle("GLOBAL", doc.title());
                    }
                }

                ragPipelineService.ingestDocument(
                        doc.title(),
                        doc.content(),
                        "GLOBAL",
                        doc.sourceType(),
                        null,
                        null,
                        "en",
                        Map.of("seeded", true, "seedVersion", SEED_VERSION)
                );
                seededCount++;
            }
            if (seededCount > 0) {
                log.info("[RAG-Seed] Upserted {} global knowledge documents (version={})", seededCount, SEED_VERSION);
            } else {
                log.debug("[RAG-Seed] All global knowledge documents are up to date ({})", SEED_VERSION);
            }
        } catch (Exception e) {
            log.warn("[RAG-Seed] Skipped global seeding: {}", e.getMessage());
        }
    }
}
