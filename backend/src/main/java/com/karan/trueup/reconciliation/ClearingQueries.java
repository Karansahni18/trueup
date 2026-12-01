package com.karan.trueup.reconciliation;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.UUID;

@Repository
public class ClearingQueries {

    /** What went into the Clearing account, what came out, and the date of its latest entry (null if none). */
    public record ClearingTotals(long debitsMinor, long creditsMinor, LocalDate lastEntryDate) {
    }

    @PersistenceContext
    private EntityManager entityManager;

    public ClearingTotals totals(UUID tenantId) {
        Object[] row = (Object[]) entityManager.createNativeQuery("""
                        SELECT COALESCE(SUM(CASE WHEN l.direction = 'DEBIT' THEN l.amount_minor END), 0),
                               COALESCE(SUM(CASE WHEN l.direction = 'CREDIT' THEN l.amount_minor END), 0),
                               CAST(MAX(e.entry_date) AS text)
                        FROM journal_lines l
                        JOIN journal_entries e ON e.tenant_id = l.tenant_id AND e.id = l.entry_id
                        JOIN accounts a ON a.tenant_id = l.tenant_id AND a.id = l.account_id
                        WHERE l.tenant_id = :tenantId AND a.code = '1100'
                        """)
                .setParameter("tenantId", tenantId)
                .getSingleResult();
        String lastDate = (String) row[2];
        return new ClearingTotals(((Number) row[0]).longValue(), ((Number) row[1]).longValue(),
                lastDate == null ? null : LocalDate.parse(lastDate));
    }
}