package com.karan.trueup.reconciliation;

import com.karan.trueup.banking.BankTransaction;
import com.karan.trueup.banking.BankTransactionRepository;
import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.common.exception.NotFoundException;
import com.karan.trueup.ledger.Account;
import com.karan.trueup.ledger.AccountRepository;
import com.karan.trueup.ledger.AccountType;
import com.karan.trueup.ledger.Direction;
import com.karan.trueup.ledger.JournalEntry;
import com.karan.trueup.ledger.JournalLine;
import com.karan.trueup.ledger.LedgerService;
import com.karan.trueup.ledger.PostEntryCommand;
import com.karan.trueup.reconciliation.ReconciliationMatcher.MatchRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExceptionResolutionServiceTest {

    private static final LocalDate DAY = LocalDate.of(2023, 11, 17);

    @Mock
    BankTransactionRepository bankTransactionRepository;

    @Mock
    ReconciliationMatchRepository matchRepository;

    @Mock
    AccountRepository accountRepository;

    @Mock
    LedgerService ledgerService;

    @Captor
    ArgumentCaptor<PostEntryCommand> commandCaptor;

    @Captor
    ArgumentCaptor<ReconciliationMatch> matchCaptor;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID transactionId = UUID.randomUUID();
    private final UUID entryId = UUID.randomUUID();
    private final UUID bankLineId = UUID.randomUUID();

    private final Account bank = account("1000", AccountType.ASSET, "USD");
    private final Account expense = account("5000", AccountType.EXPENSE, "USD");
    private final Account revenue = account("4000", AccountType.REVENUE, "USD");

    private final ExceptionResolutionService service() {
        return new ExceptionResolutionService(
                bankTransactionRepository, matchRepository, accountRepository, ledgerService);
    }

    private Account account(String code, AccountType type, String currency) {
        Account account = new Account(tenantId, code, code + " account", type, currency);
        ReflectionTestUtils.setField(account, "id", UUID.randomUUID());
        return account;
    }

    private BankTransaction transaction(long amount, String description) {
        BankTransaction transaction = new BankTransaction(
                tenantId, UUID.randomUUID(), DAY, description, null, amount, "USD");
        ReflectionTestUtils.setField(transaction, "id", transactionId);
        return transaction;
    }

    /** What the pretend ledger returns: an entry whose Bank line has a known id. */
    private JournalEntry postedEntry(Account other, Direction bankDirection, long amount) {
        JournalEntry entry = new JournalEntry(tenantId, DAY, "posted");
        ReflectionTestUtils.setField(entry, "id", entryId);
        JournalLine bankLine = entry.addLine(bank, bankDirection, amount);
        ReflectionTestUtils.setField(bankLine, "id", bankLineId);
        entry.addLine(other, bankDirection == Direction.DEBIT ? Direction.CREDIT : Direction.DEBIT, amount);
        return entry;
    }

    private void transactionExists(BankTransaction transaction) {
        when(bankTransactionRepository.findById(transactionId)).thenReturn(Optional.of(transaction));
        when(matchRepository.existsByTenantIdAndBankTransactionId(tenantId, transactionId)).thenReturn(false);
    }

    private void accountsExist(Account other) {
        when(accountRepository.findByTenantIdAndCode(tenantId, "1000")).thenReturn(Optional.of(bank));
        when(accountRepository.findByTenantIdAndCode(tenantId, other.getCode())).thenReturn(Optional.of(other));
    }

    @Test
    void moneyOut_debitsTheChosenAccount_creditsTheBank_andMatchesTheBankLine() {
        transactionExists(transaction(-300, "BANK FEE"));
        accountsExist(expense);
        when(ledgerService.postEntry(any())).thenReturn(postedEntry(expense, Direction.CREDIT, 300));

        RecordBankTransactionResponse response = service().recordBankTransaction(tenantId, transactionId, "5000", null);

        verify(ledgerService).postEntry(commandCaptor.capture());
        PostEntryCommand command = commandCaptor.getValue();
        assertThat(command.tenantId()).isEqualTo(tenantId);
        assertThat(command.entryDate()).isEqualTo(DAY);
        assertThat(command.description()).isEqualTo("Bank: BANK FEE");
        assertThat(command.lines()).containsExactly(
                new PostEntryCommand.Line(expense.getId(), Direction.DEBIT, 300),
                new PostEntryCommand.Line(bank.getId(), Direction.CREDIT, 300));

        verify(matchRepository).saveAndFlush(matchCaptor.capture());
        ReconciliationMatch match = matchCaptor.getValue();
        assertThat(match.getTenantId()).isEqualTo(tenantId);
        assertThat(match.getBankTransactionId()).isEqualTo(transactionId);
        assertThat(match.getJournalLineId()).isEqualTo(bankLineId);
        assertThat(match.getRule()).isEqualTo(MatchRule.MANUAL);
        assertThat(match.getConfidence()).isEqualTo(100);

        assertThat(response.journalEntryId()).isEqualTo(entryId);
        assertThat(response.accountCode()).isEqualTo("5000");
    }

    @Test
    void moneyIn_debitsTheBank_andCreditsTheChosenAccount() {
        transactionExists(transaction(2500, "CASH DEPOSIT"));
        accountsExist(revenue);
        when(ledgerService.postEntry(any())).thenReturn(postedEntry(revenue, Direction.DEBIT, 2500));

        service().recordBankTransaction(tenantId, transactionId, "4000", null);

        verify(ledgerService).postEntry(commandCaptor.capture());
        assertThat(commandCaptor.getValue().lines()).containsExactly(
                new PostEntryCommand.Line(bank.getId(), Direction.DEBIT, 2500),
                new PostEntryCommand.Line(revenue.getId(), Direction.CREDIT, 2500));
    }

    @Test
    void aDescriptionFromThePerson_isUsedInsteadOfTheDefault() {
        transactionExists(transaction(-300, "BANK FEE"));
        accountsExist(expense);
        when(ledgerService.postEntry(any())).thenReturn(postedEntry(expense, Direction.CREDIT, 300));

        RecordBankTransactionResponse response =
                service().recordBankTransaction(tenantId, transactionId, "5000", "  Monthly bank fee  ");

        verify(ledgerService).postEntry(commandCaptor.capture());
        assertThat(commandCaptor.getValue().description()).isEqualTo("Monthly bank fee");
        assertThat(response.description()).isEqualTo("Monthly bank fee");
    }

    @Test
    void aVeryLongBankDescription_isCutToWhatTheLedgerAllows() {
        transactionExists(transaction(-300, "X".repeat(500)));
        accountsExist(expense);
        when(ledgerService.postEntry(any())).thenReturn(postedEntry(expense, Direction.CREDIT, 300));

        service().recordBankTransaction(tenantId, transactionId, "5000", null);

        verify(ledgerService).postEntry(commandCaptor.capture());
        assertThat(commandCaptor.getValue().description()).hasSize(500);
    }

    @Test
    void aBankLineThatDoesNotExist_isNotFound() {
        when(bankTransactionRepository.findById(transactionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().recordBankTransaction(tenantId, transactionId, "5000", null))
                .isInstanceOf(NotFoundException.class);

        verifyNoInteractions(ledgerService);
    }

    @Test
    void aBankLineOfAnotherBusiness_looksLikeItDoesNotExist() {
        BankTransaction foreign = new BankTransaction(
                UUID.randomUUID(), UUID.randomUUID(), DAY, "BANK FEE", null, -300, "USD");
        when(bankTransactionRepository.findById(transactionId)).thenReturn(Optional.of(foreign));

        assertThatThrownBy(() -> service().recordBankTransaction(tenantId, transactionId, "5000", null))
                .isInstanceOf(NotFoundException.class);

        verifyNoInteractions(ledgerService, matchRepository);
    }

    @Test
    void aBankLineThatIsAlreadyMatched_isRefused_andNothingIsPosted() {
        when(bankTransactionRepository.findById(transactionId)).thenReturn(Optional.of(transaction(-300, "BANK FEE")));
        when(matchRepository.existsByTenantIdAndBankTransactionId(tenantId, transactionId)).thenReturn(true);

        assertThatThrownBy(() -> service().recordBankTransaction(tenantId, transactionId, "5000", null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already matched");

        verifyNoInteractions(ledgerService);
    }

    @Test
    void anAccountCodeThatDoesNotExist_isRefused() {
        transactionExists(transaction(-300, "BANK FEE"));
        when(accountRepository.findByTenantIdAndCode(tenantId, "1000")).thenReturn(Optional.of(bank));
        when(accountRepository.findByTenantIdAndCode(tenantId, "9999")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().recordBankTransaction(tenantId, transactionId, "9999", null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no account with code 9999");

        verifyNoInteractions(ledgerService);
    }

    @Test
    void theBankAccountItself_cannotBeTheOtherSide() {
        transactionExists(transaction(-300, "BANK FEE"));
        when(accountRepository.findByTenantIdAndCode(tenantId, "1000")).thenReturn(Optional.of(bank));

        assertThatThrownBy(() -> service().recordBankTransaction(tenantId, transactionId, "1000", null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("other than the Bank account");

        verifyNoInteractions(ledgerService);
    }

    @Test
    void anAccountInAnotherCurrency_isRefused() {
        Account euroExpense = account("5300", AccountType.EXPENSE, "EUR");
        transactionExists(transaction(-300, "BANK FEE"));
        accountsExist(euroExpense);

        assertThatThrownBy(() -> service().recordBankTransaction(tenantId, transactionId, "5300", null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("EUR");

        verifyNoInteractions(ledgerService);
    }

    @Test
    void ifSomeoneMatchesItAtTheSameTime_itBecomesAConflict() {
        transactionExists(transaction(-300, "BANK FEE"));
        accountsExist(expense);
        when(ledgerService.postEntry(any())).thenReturn(postedEntry(expense, Direction.CREDIT, 300));
        when(matchRepository.saveAndFlush(any(ReconciliationMatch.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> service().recordBankTransaction(tenantId, transactionId, "5000", null))
                .isInstanceOf(ConflictException.class);
    }
}