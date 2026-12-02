-- One row per AI call that came back: the tokens the AI service counted (what it bills on) and
-- what that cost in US dollars at the model's list price. Feeds Reports → AI Usage, to compare
-- with the AI service's own billing. Append-only.
CREATE TABLE ai_usage_log (
    usage_id        UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    used_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    model           VARCHAR(80)  NOT NULL,
    purpose         VARCHAR(150) NOT NULL,
    transaction_id  VARCHAR(64),
    prompt_tokens   INT NOT NULL DEFAULT 0,
    cached_tokens   INT NOT NULL DEFAULT 0,
    output_tokens   INT NOT NULL DEFAULT 0,
    thinking_tokens INT NOT NULL DEFAULT 0,
    total_tokens    INT NOT NULL DEFAULT 0,
    cost_usd        NUMERIC(14, 8) NOT NULL DEFAULT 0
);

CREATE INDEX idx_ai_usage_log_used_at ON ai_usage_log (used_at);
