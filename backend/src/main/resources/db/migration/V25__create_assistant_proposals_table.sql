-- A change the assistant has PREPARED for someone to review (Phase 16b). The assistant never writes: it names which rows and
-- which category, the server freezes that list here, shows it, and only the person's own Apply click carries it out. Frozen so
-- "Apply" changes exactly what the card showed; short-lived so a stale suggestion cannot be applied later; applied once.
CREATE TABLE assistant_proposals (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID NOT NULL REFERENCES users(id),
    kind            VARCHAR(12) NOT NULL,
    statement_id    UUID REFERENCES statements(id) ON DELETE CASCADE,
    target_ids      JSONB NOT NULL,
    row_count       INTEGER NOT NULL,
    category_id     UUID REFERENCES categories(id) ON DELETE CASCADE,
    merchant_id     UUID REFERENCES merchants(id) ON DELETE CASCADE,
    remember_payee  BOOLEAN NOT NULL DEFAULT FALSE,
    status          VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ NOT NULL,
    resolved_at     TIMESTAMPTZ,
    CONSTRAINT chk_assistant_proposals_kind CHECK (kind IN ('LEDGER', 'STATEMENT')),
    CONSTRAINT chk_assistant_proposals_status CHECK (status IN ('PENDING', 'APPLIED', 'CANCELLED')),
    CONSTRAINT chk_assistant_proposals_change CHECK (category_id IS NOT NULL OR merchant_id IS NOT NULL),
    CONSTRAINT chk_assistant_proposals_statement CHECK (kind <> 'STATEMENT' OR statement_id IS NOT NULL),
    CONSTRAINT chk_assistant_proposals_rows CHECK (row_count BETWEEN 1 AND 500)
);

CREATE INDEX idx_assistant_proposals_user_status ON assistant_proposals (user_id, status);

ALTER TABLE assistant_proposals ENABLE ROW LEVEL SECURITY;
ALTER TABLE assistant_proposals FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant ON assistant_proposals
    USING (user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('app.current_user_id', true), '')::uuid);
