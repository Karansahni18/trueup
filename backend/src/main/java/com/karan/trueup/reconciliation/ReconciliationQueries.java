package com.karan.trueup.reconciliation;

import com.karan.trueup.reconciliation.ReconciliationMatcher.BankItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.LedgerItem;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import java.util.Optional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class ReconciliationQueries {

    @PersistenceContext
    private EntityManager entityManager;

    /** Bank statement lines that have no match yet. Money in is positive, money out is negative. */
    public List<BankItem> unmatchedBankItems(UUID tenantId) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT t.id, CAST(t.posted_date AS text), t.description, t.reference, t.amount_minor
                        FROM bank_transactions t
                        WHERE t.tenant_id = :tenantId
                          AND NOT EXISTS (SELECT 1 FROM reconciliation_matches m
                                          WHERE m.tenant_id = t.tenant_id AND m.bank_transaction_id = t.id)
                        ORDER BY t.posted_date, t.id
                        """)
                .setParameter("tenantId", tenantId)
                .getResultList();

        List<BankItem> items = new ArrayList<>();
        for (Object row : rows) {
            Object[] c = (Object[]) row;
            items.add(new BankItem((UUID) c[0], LocalDate.parse((String) c[1]),
                    ((Number) c[4]).longValue(), (String) c[2], (String) c[3]));
        }
        return items;
    }

    /** Lines of the Bank account (code 1000) that have no match yet. A debit is plus, a credit is minus. */
    public List<LedgerItem> unmatchedLedgerItems(UUID tenantId) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT l.id, CAST(e.entry_date AS text), e.description,
                               CASE WHEN l.direction = 'DEBIT' THEN l.amount_minor ELSE -l.amount_minor END
                        FROM journal_lines l
                        JOIN journal_entries e ON e.tenant_id = l.tenant_id AND e.id = l.entry_id
                        JOIN accounts a ON a.tenant_id = l.tenant_id AND a.id = l.account_id
                        WHERE l.tenant_id = :tenantId
                          AND a.code = '1000'
                          AND NOT EXISTS (SELECT 1 FROM reconciliation_matches m
                                          WHERE m.tenant_id = l.tenant_id AND m.journal_line_id = l.id)
                        ORDER BY e.entry_date, l.id
                        """)
                .setParameter("tenantId", tenantId)
                .getResultList();

        List<LedgerItem> items = new ArrayList<>();
        for (Object row : rows) {
            Object[] c = (Object[]) row;
            items.add(new LedgerItem((UUID) c[0], LocalDate.parse((String) c[1]),
                    ((Number) c[3]).longValue(), (String) c[2]));
        }
        return items;
    }

    /** The saved matches, each with both sides spelled out so a person can read them. */
    public List<ReconciliationMatchResponse> matches(UUID tenantId) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT m.id, m.bank_transaction_id, m.journal_line_id,
                               CAST(t.posted_date AS text), t.description, t.amount_minor,
                               CAST(e.entry_date AS text), e.description, m.match_rule, m.confidence
                        FROM reconciliation_matches m
                        JOIN bank_transactions t ON t.tenant_id = m.tenant_id AND t.id = m.bank_transaction_id
                        JOIN journal_lines l ON l.tenant_id = m.tenant_id AND l.id = m.journal_line_id
                        JOIN journal_entries e ON e.tenant_id = l.tenant_id AND e.id = l.entry_id
                        WHERE m.tenant_id = :tenantId
                        ORDER BY t.posted_date DESC, m.id
                        """)
                .setParameter("tenantId", tenantId)
                .getResultList();

        List<ReconciliationMatchResponse> matches = new ArrayList<>();
        for (Object row : rows) {
            Object[] c = (Object[]) row;
            matches.add(new ReconciliationMatchResponse(
                    (UUID) c[0], (UUID) c[1], (UUID) c[2],
                    LocalDate.parse((String) c[3]), (String) c[4], ((Number) c[5]).longValue(),
                    LocalDate.parse((String) c[6]), (String) c[7],
                    (String) c[8], ((Number) c[9]).intValue()));
        }
        return matches;
    }

    /** The currency of the business's Bank account (code 1000), if it has one. */
    public Optional<String> bankCurrency(UUID tenantId) {
        List<?> rows = entityManager.createNativeQuery(
                        "SELECT currency FROM accounts WHERE tenant_id = :tenantId AND code = '1000'")
                .setParameter("tenantId", tenantId)
                .getResultList();
        return rows.isEmpty() ? Optional.empty() : Optional.of((String) rows.get(0));
    }
}