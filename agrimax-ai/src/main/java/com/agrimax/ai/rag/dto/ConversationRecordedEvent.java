package com.agrimax.ai.rag.dto;

import java.util.UUID;

/**
 * Decoupled application event emitted after a non-trivial conversation turn is recorded,
 * allowing {@code SelfLearningService} to distill durable facts asynchronously.
 */
public record ConversationRecordedEvent(
        String sessionId,
        UUID userId,
        String userText,
        String assistantReply,
        String intent,
        String language
) {
}
