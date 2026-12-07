package com.karan.trueup.reconciliation;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What this business decided before: each bank line a person recorded by hand, and the account they chose.
 * This is the memory that suggestions learn from. It is read straight from the ledger, so it can never
 * drift from what was actually recorded, and it only ever holds one business's own decisions.
 */
@Repository
public class PastDecisions {

    private static final int LIMIT = 300;

    /** One earlier decision: this narration, in this direction, went to this account. */
    public record Decision(String description, boolean moneyIn, String accountCode) {
    }

    @PersistenceContext
    private EntityManager entityManager;

    /** The most recent decisions first. */
    @Transactional(readOnly = true)
    public List<Decision> recent(UUID tenantId) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT t.description, t.amount_minor, a.code
                        FROM reconciliation_matches m
                        JOIN bank_transactions t ON t.tenant_id = m.tenant_id AND t.id = m.bank_transaction_id
                        JOIN journal_lines bank_side ON bank_side.tenant_id = m.tenant_id AND bank_side.id = m.journal_line_id
                        JOIN journal_lines other_side ON other_side.tenant_id = bank_side.tenant_id
                                                     AND other_side.entry_id = bank_side.entry_id
                                                     AND other_side.id <> bank_side.id
                        JOIN accounts a ON a.tenant_id = other_side.tenant_id AND a.id = other_side.account_id
                        WHERE m.tenant_id = :tenantId AND m.match_rule = 'MANUAL'
                        ORDER BY m.matched_at DESC
                        LIMIT :limit
                        """)
                .setParameter("tenantId", tenantId)
                .setParameter("limit", LIMIT)
                .getResultList();

        List<Decision> decisions = new ArrayList<>();
        for (Object row : rows) {
            Object[] c = (Object[]) row;
            decisions.add(new Decision((String) c[0], ((Number) c[1]).longValue() > 0, (String) c[2]));
        }
        return decisions;
    }
}
