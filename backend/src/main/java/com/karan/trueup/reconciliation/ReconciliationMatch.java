package com.karan.trueup.reconciliation;

import com.karan.trueup.reconciliation.ReconciliationMatcher.MatchRule;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_matches")
public class ReconciliationMatch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "bank_transaction_id", nullable = false, updatable = false)
    private UUID bankTransactionId;

    @Column(name = "journal_line_id", nullable = false, updatable = false)
    private UUID journalLineId;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_rule", nullable = false, updatable = false, length = 30)
    private MatchRule rule;

    @Column(nullable = false, updatable = false)
    private int confidence;

    @Column(name = "matched_at", nullable = false, updatable = false)
    private Instant matchedAt = Instant.now();

    protected ReconciliationMatch() {
        // required by JPA
    }

    public ReconciliationMatch(UUID tenantId, UUID bankTransactionId, UUID journalLineId,
                               MatchRule rule, int confidence) {
        this.tenantId = tenantId;
        this.bankTransactionId = bankTransactionId;
        this.journalLineId = journalLineId;
        this.rule = rule;
        this.confidence = confidence;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTenantId() {
        return tenantId;
    }

    public UUID getBankTransactionId() {
        return bankTransactionId;
    }

    public UUID getJournalLineId() {
        return journalLineId;
    }

    public MatchRule getRule() {
        return rule;
    }

    public int getConfidence() {
        return confidence;
    }

    public Instant getMatchedAt() {
        return matchedAt;
    }
}