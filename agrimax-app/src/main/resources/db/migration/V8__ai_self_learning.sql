-- V8: Persistent AI feedback & self-learning knowledge storage
CREATE TABLE IF NOT EXISTS ai.ai_feedback (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id      VARCHAR(120),
    user_id         UUID,
    question        TEXT NOT NULL,
    previous_answer TEXT,
    rating          VARCHAR(10) NOT NULL,
    correction      TEXT,
    scope           VARCHAR(20) NOT NULL DEFAULT 'USER',
    created_at      TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ai_feedback_created
    ON ai.ai_feedback (created_at DESC);

CREATE INDEX IF NOT EXISTS idx_kb_scope_title
    ON ai.knowledge_documents (scope, title);
