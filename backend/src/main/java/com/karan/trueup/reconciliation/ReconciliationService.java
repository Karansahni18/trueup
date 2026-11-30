package com.karan.trueup.reconciliation;

import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.reconciliation.ReconciliationMatcher.BankItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.LedgerItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.ReconciliationResult;
import com.karan.trueup.reconciliation.ReconciliationMatcher.Unmatched;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    /**
     * Lines the matcher looked at and could not pair, each with a reason and an explanation.
     * Lines that would match on the next run are not exceptions, so they are left out.
     */
    @Transactional(readOnly = true)
    public ReconciliationExceptionsResponse exceptions(UUID tenantId) {
        List<BankItem> bank = queries.unmatchedBankItems(tenantId);
        List<LedgerItem> ledger = queries.unmatchedLedgerItems(tenantId);
        ReconciliationResult result = matcher.match(bank, ledger);
        String currency = queries.bankCurrency(tenantId).orElse("USD");
        int tolerance = matcher.toleranceDays();

        Map<UUID, BankItem> bankById = new HashMap<>();
        for (BankItem item : bank) {
            bankById.put(item.id(), item);
        }
        Map<UUID, LedgerItem> ledgerById = new HashMap<>();
        for (LedgerItem item : ledger) {
            ledgerById.put(item.id(), item);
        }

        List<UnmatchedBankLine> bankLines = new ArrayList<>();
        for (Unmatched unmatched : result.unmatchedBank()) {
            BankItem item = bankById.get(unmatched.id());
            bankLines.add(new UnmatchedBankLine(item.id(), item.date(), item.description(), item.reference(),
                    item.amountMinor(), unmatched.reason().name(),
                    ExceptionExplainer.explainBank(item, unmatched.reason(), currency, tolerance)));
        }

        List<UnmatchedLedgerLine> ledgerLines = new ArrayList<>();
        for (Unmatched unmatched : result.unmatchedLedger()) {
            LedgerItem item = ledgerById.get(unmatched.id());
            ledgerLines.add(new UnmatchedLedgerLine(item.id(), item.date(), item.description(),
                    item.amountMinor(), unmatched.reason().name(),
                    ExceptionExplainer.explainLedger(item, unmatched.reason(), currency, tolerance)));
        }

        return new ReconciliationExceptionsResponse(currency, bankLines, ledgerLines);
    }
}