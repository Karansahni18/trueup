package com.karan.trueup.reconciliation;

import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.reconciliation.ReconciliationMatcher.ReconciliationResult;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class ReconciliationService {

    private final ReconciliationQueries queries;
    private final ReconciliationMatchRepository matchRepository;
    private final ReconciliationMatcher matcher;

    public ReconciliationService(ReconciliationQueries queries,
                                 ReconciliationMatchRepository matchRepository,
                                 ReconciliationMatcher matcher) {
        this.queries = queries;
        this.matchRepository = matchRepository;
        this.matcher = matcher;
    }

    @Transactional
    public ReconciliationRunResponse run(UUID tenantId) {
        ReconciliationResult result = matcher.match(
                queries.unmatchedBankItems(tenantId),
                queries.unmatchedLedgerItems(tenantId));

        List<ReconciliationMatch> toSave = result.matches().stream()
                .map(m -> new ReconciliationMatch(tenantId, m.bankId(), m.ledgerId(), m.rule(), m.confidence()))
                .toList();

        if (!toSave.isEmpty()) {
            try {
                matchRepository.saveAllAndFlush(toSave);
            } catch (DataIntegrityViolationException ex) {
                throw new ConflictException(
                        "Another reconciliation run was working at the same time. Please try again.");
            }
        }

        return new ReconciliationRunResponse(
                toSave.size(), result.unmatchedBank().size(), result.unmatchedLedger().size());
    }

    @Transactional(readOnly = true)
    public List<ReconciliationMatchResponse> matches(UUID tenantId) {
        return queries.matches(tenantId);
    }
}