package com.karan.trueup.reconciliation;

import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.ledger.Account;
import com.karan.trueup.ledger.AccountRepository;
import com.karan.trueup.ledger.Direction;
import com.karan.trueup.ledger.JournalEntry;
import com.karan.trueup.ledger.LedgerService;
import com.karan.trueup.ledger.PostEntryCommand;
import com.karan.trueup.reconciliation.ClearingQueries.ClearingTotals;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
public class ClearingService {

    private static final String CLEARING_CODE = "1100";
    private static final String FEES_CODE = "5000";
    private static final String DEFAULT_DESCRIPTION = "Stripe fees";
    private static final int MAX_DESCRIPTION_LENGTH = 500;

    private final ClearingQueries queries;
    private final AccountRepository accountRepository;
    private final LedgerService ledgerService;

    public ClearingService(ClearingQueries queries, AccountRepository accountRepository, LedgerService ledgerService) {
        this.queries = queries;
        this.accountRepository = accountRepository;
        this.ledgerService = ledgerService;
    }

    @Transactional(readOnly = true)
    public ClearingResponse overview(UUID tenantId) {
        Account clearing = clearingAccount(tenantId);
        ClearingTotals totals = queries.totals(tenantId);
        long balance = Math.subtractExact(totals.debitsMinor(), totals.creditsMinor());
        return new ClearingResponse(clearing.getCurrency(), totals.debitsMinor(), totals.creditsMinor(),
                balance, explain(balance, clearing.getCurrency()));
    }

    @Transactional
    public RecordFeesResponse recordFees(UUID tenantId, long amountMinor, String description) {
        if (amountMinor <= 0) {
            throw new BadRequestException("The fee amount must be more than zero.");
        }
        Account clearing = clearingAccount(tenantId);
        Account fees = accountRepository.findByTenantIdAndCode(tenantId, FEES_CODE)
                .orElseThrow(() -> new ConflictException("This business has no Processing Fees account (code 5000)."));
        if (!fees.getCurrency().equals(clearing.getCurrency())) {
            throw new BadRequestException("The Clearing and Processing Fees accounts use different currencies.");
        }

        ClearingTotals totals = queries.totals(tenantId);
        long balance = Math.subtractExact(totals.debitsMinor(), totals.creditsMinor());
        String currency = clearing.getCurrency();
        if (amountMinor > balance) {
            throw new BadRequestException("Clearing only holds " + ExceptionExplainer.money(Math.max(balance, 0), currency)
                    + ", so " + ExceptionExplainer.money(amountMinor, currency) + " cannot be recorded as fees.");
        }

        String text = (description == null || description.isBlank()) ? DEFAULT_DESCRIPTION : description.trim();
        if (text.length() > MAX_DESCRIPTION_LENGTH) {
            text = text.substring(0, MAX_DESCRIPTION_LENGTH);
        }
        LocalDate date = totals.lastEntryDate() != null ? totals.lastEntryDate() : LocalDate.now();

        JournalEntry entry = ledgerService.postEntry(new PostEntryCommand(tenantId, date, text,
                List.of(new PostEntryCommand.Line(fees.getId(), Direction.DEBIT, amountMinor),
                        new PostEntryCommand.Line(clearing.getId(), Direction.CREDIT, amountMinor))));

        return new RecordFeesResponse(entry.getId(), balance - amountMinor);
    }

    private Account clearingAccount(UUID tenantId) {
        return accountRepository.findByTenantIdAndCode(tenantId, CLEARING_CODE)
                .orElseThrow(() -> new ConflictException(
                        "This business has no Payment Processor Clearing account (code 1100)."));
    }

    private static String explain(long balance, String currency) {
        if (balance == 0) {
            return "Clearing is empty. Everything that was charged has been paid out or recorded as fees.";
        }
        if (balance > 0) {
            return "Clearing still holds " + ExceptionExplainer.money(balance, currency)
                    + ". That is money Stripe has not paid out yet, or fees and refunds that are not recorded."
                    + " Compare it with your Stripe payout report, then record the fees you find.";
        }
        return "Clearing is below zero by " + ExceptionExplainer.money(balance, currency)
                + ". More has been paid out than was charged, so a charge may be missing.";
    }
}