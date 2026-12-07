package com.karan.trueup.insights;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The numbers a briefing is built from. Every query is limited to one business. */
@Repository
public class BriefingQueries {

    public record Flow(long inMinor, long outMinor, int lines) {
    }

    public record AccountTotal(String name, long totalMinor) {
    }

    public record BigLine(String description, long amountMinor, LocalDate date) {
    }

    @PersistenceContext
    private EntityManager entityManager;

    /** The date of the newest bank line, which is where "the last 30 days" ends. */
    @Transactional(readOnly = true)
    public Optional<LocalDate> latestBankDate(UUID tenantId) {
        Object latest = entityManager.createNativeQuery(
                        "SELECT CAST(max(posted_date) AS text) FROM bank_transactions WHERE tenant_id = :tenantId")
                .setParameter("tenantId", tenantId)
                .getSingleResult();
        return latest == null ? Optional.empty() : Optional.of(LocalDate.parse((String) latest));
    }

    @Transactional(readOnly = true)
    public Flow bankFlow(UUID tenantId, LocalDate from, LocalDate to) {
        Object[] row = (Object[]) entityManager.createNativeQuery("""
                        SELECT coalesce(sum(CASE WHEN amount_minor > 0 THEN amount_minor ELSE 0 END), 0),
                               coalesce(sum(CASE WHEN amount_minor < 0 THEN -amount_minor ELSE 0 END), 0),
                               count(*)
                        FROM bank_transactions
                        WHERE tenant_id = :tenantId AND posted_date BETWEEN :from AND :to
                        """)
                .setParameter("tenantId", tenantId)
                .setParameter("from", from)
                .setParameter("to", to)
                .getSingleResult();
        return new Flow(((Number) row[0]).longValue(), ((Number) row[1]).longValue(), ((Number) row[2]).intValue());
    }

    /** What was recorded in the books under each expense (or income) account in the period, biggest first. */
    @Transactional(readOnly = true)
    public List<AccountTotal> totalsByAccount(UUID tenantId, String accountType, LocalDate from, LocalDate to) {
        // Expenses grow with debits and income with credits; the other direction is a correction.
        String grows = accountType.equals("EXPENSE") ? "DEBIT" : "CREDIT";
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT a.name,
                               sum(CASE WHEN l.direction = :grows THEN l.amount_minor ELSE -l.amount_minor END) AS total
                        FROM journal_lines l
                        JOIN journal_entries e ON e.tenant_id = l.tenant_id AND e.id = l.entry_id
                        JOIN accounts a ON a.tenant_id = l.tenant_id AND a.id = l.account_id
                        WHERE l.tenant_id = :tenantId AND a.type = :type AND e.entry_date BETWEEN :from AND :to
                        GROUP BY a.name
                        HAVING sum(CASE WHEN l.direction = :grows THEN l.amount_minor ELSE -l.amount_minor END) > 0
                        ORDER BY total DESC
                        """)
                .setParameter("tenantId", tenantId)
                .setParameter("type", accountType)
                .setParameter("grows", grows)
                .setParameter("from", from)
                .setParameter("to", to)
                .getResultList();
        List<AccountTotal> totals = new ArrayList<>();
        for (Object row : rows) {
            Object[] c = (Object[]) row;
            totals.add(new AccountTotal((String) c[0], ((Number) c[1]).longValue()));
        }
        return totals;
    }

    @Transactional(readOnly = true)
    public Optional<BigLine> largestPayment(UUID tenantId, LocalDate from, LocalDate to) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT description, amount_minor, CAST(posted_date AS text)
                        FROM bank_transactions
                        WHERE tenant_id = :tenantId AND amount_minor < 0 AND posted_date BETWEEN :from AND :to
                        ORDER BY amount_minor ASC, posted_date DESC, id
                        LIMIT 1
                        """)
                .setParameter("tenantId", tenantId)
                .setParameter("from", from)
                .setParameter("to", to)
                .getResultList();
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Object[] c = (Object[]) rows.get(0);
        return Optional.of(new BigLine((String) c[0], -((Number) c[1]).longValue(), LocalDate.parse((String) c[2])));
    }

    @Transactional(readOnly = true)
    public int unexplainedBankLines(UUID tenantId) {
        Object count = entityManager.createNativeQuery("""
                        SELECT count(*) FROM bank_transactions t
                        WHERE t.tenant_id = :tenantId
                          AND NOT EXISTS (SELECT 1 FROM reconciliation_matches m
                                          WHERE m.tenant_id = t.tenant_id AND m.bank_transaction_id = t.id)
                        """)
                .setParameter("tenantId", tenantId)
                .getSingleResult();
        return ((Number) count).intValue();
    }
}
