package com.karan.trueup.reconciliation;

import com.karan.trueup.banking.BankTransaction;
import com.karan.trueup.banking.BankTransactionRepository;
import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.common.exception.NotFoundException;
import com.karan.trueup.ledger.Account;
import com.karan.trueup.ledger.AccountRepository;
import com.karan.trueup.ledger.Direction;
import com.karan.trueup.ledger.JournalEntry;
import com.karan.trueup.ledger.JournalLine;
import com.karan.trueup.ledger.LedgerService;
import com.karan.trueup.ledger.PostEntryCommand;
import com.karan.trueup.reconciliation.ReconciliationMatcher.MatchRule;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Fixes an exception: records the missing bank line in the ledger and matches it. */
@Service
public class ExceptionResolutionService {

    private static final String BANK_ACCOUNT_CODE = "1000";
    private static final int MAX_DESCRIPTION_LENGTH = 500;

    private final BankTransactionRepository bankTransactionRepository;
    private final ReconciliationMatchRepository matchRepository;
    private final AccountRepository accountRepository;
    private final LedgerService ledgerService;

    public ExceptionResolutionService(BankTransactionRepository bankTransactionRepository,
                                      ReconciliationMatchRepository matchRepository,
                                      AccountRepository accountRepository,
                                      LedgerService ledgerService) {
        this.bankTransactionRepository = bankTransactionRepository;
        this.matchRepository = matchRepository;
        this.accountRepository = accountRepository;
        this.ledgerService = ledgerService;
    }

    @Transactional
    public RecordBankTransactionResponse recordBankTransaction(UUID tenantId, UUID bankTransactionId,
                                                               String accountCode, String description) {
        BankTransaction transaction = bankTransactionRepository.findById(bankTransactionId)
                .filter(t -> t.getTenantId().equals(tenantId))
                .orElseThrow(() -> new NotFoundException("Bank transaction not found."));

        if (matchRepository.existsByTenantIdAndBankTransactionId(tenantId, bankTransactionId)) {
            throw new ConflictException("This bank transaction is already matched.");
        }

        Account bank = accountRepository.findByTenantIdAndCode(tenantId, BANK_ACCOUNT_CODE)
                .orElseThrow(() -> new ConflictException("This business has no Bank account (code 1000)."));
        Account other = accountRepository.findByTenantIdAndCode(tenantId, accountCode)
                .orElseThrow(() -> new BadRequestException("There is no account with code " + accountCode + "."));
        if (other.getId().equals(bank.getId())) {
            throw new BadRequestException("Choose an account other than the Bank account.");
        }
        if (!other.getCurrency().equals(transaction.getCurrency())) {
            throw new BadRequestException("Account " + accountCode + " is in " + other.getCurrency()
                    + " but the bank line is in " + transaction.getCurrency() + ".");
        }

        long amount = Math.abs(transaction.getAmountMinor());
        boolean moneyIn = transaction.getAmountMinor() > 0;
        List<PostEntryCommand.Line> lines = moneyIn
                ? List.of(new PostEntryCommand.Line(bank.getId(), Direction.DEBIT, amount),
                          new PostEntryCommand.Line(other.getId(), Direction.CREDIT, amount))
                : List.of(new PostEntryCommand.Line(other.getId(), Direction.DEBIT, amount),
                          new PostEntryCommand.Line(bank.getId(), Direction.CREDIT, amount));

        String text = (description == null || description.isBlank())
                ? "Bank: " + transaction.getDescription()
                : description.trim();
        if (text.length() > MAX_DESCRIPTION_LENGTH) {
            text = text.substring(0, MAX_DESCRIPTION_LENGTH);
        }

        JournalEntry entry = ledgerService.postEntry(
                new PostEntryCommand(tenantId, transaction.getPostedDate(), text, lines));

        JournalLine bankLine = entry.getLines().stream()
                .filter(line -> line.getAccount().getId().equals(bank.getId()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("The new entry has no Bank line"));

        ReconciliationMatch match = new ReconciliationMatch(
                tenantId, transaction.getId(), bankLine.getId(), MatchRule.MANUAL, 100);
        try {
            matchRepository.saveAndFlush(match);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("This bank transaction was matched at the same time by someone else.");
        }

        return new RecordBankTransactionResponse(entry.getId(), match.getId(), accountCode, text);
    }
}