package com.agrimax.ai.rag.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_feedback", schema = "ai")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AiFeedback {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "session_id", length = 120)
    private String sessionId;

    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String question;

    @Column(name = "previous_answer", columnDefinition = "TEXT")
    private String previousAnswer;

    @Column(nullable = false, length = 10)
    private String rating; // UP | DOWN

    @Column(columnDefinition = "TEXT")
    private String correction;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String scope = "USER";

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
