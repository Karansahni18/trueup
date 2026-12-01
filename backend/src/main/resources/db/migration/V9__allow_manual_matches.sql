-- A person can now pair a bank line with a ledger line themselves.
ALTER TABLE reconciliation_matches DROP CONSTRAINT ck_reconciliation_matches_rule;
ALTER TABLE reconciliation_matches
    ADD CONSTRAINT ck_reconciliation_matches_rule
    CHECK (match_rule IN ('REFERENCE', 'AMOUNT_AND_DATE', 'MANUAL'));