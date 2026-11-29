-- Composite keys, so a match can point at a row using (business id, row id).
ALTER TABLE bank_transactions
    ADD CONSTRAINT uq_bank_transactions_tenant_id UNIQUE (tenant_id, id);
ALTER TABLE journal_lines
    ADD CONSTRAINT uq_journal_lines_tenant_id UNIQUE (tenant_id, id);

-- One row per pairing of a bank line with a ledger line.
CREATE TABLE reconciliation_matches (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID        NOT NULL REFERENCES tenants (id),
    bank_transaction_id UUID        NOT NULL,
    journal_line_id     UUID        NOT NULL,
    match_rule          VARCHAR(30) NOT NULL,
    confidence          INT         NOT NULL,
    matched_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_reconciliation_matches_bank FOREIGN KEY (tenant_id, bank_transaction_id)
        REFERENCES bank_transactions (tenant_id, id),
    CONSTRAINT fk_reconciliation_matches_line FOREIGN KEY (tenant_id, journal_line_id)
        REFERENCES journal_lines (tenant_id, id),
    CONSTRAINT uq_reconciliation_matches_bank UNIQUE (bank_transaction_id),
    CONSTRAINT uq_reconciliation_matches_line UNIQUE (journal_line_id),
    CONSTRAINT ck_reconciliation_matches_rule CHECK (match_rule IN ('REFERENCE', 'AMOUNT_AND_DATE')),
    CONSTRAINT ck_reconciliation_matches_confidence CHECK (confidence BETWEEN 0 AND 100)
);

CREATE INDEX idx_reconciliation_matches_tenant ON reconciliation_matches (tenant_id);