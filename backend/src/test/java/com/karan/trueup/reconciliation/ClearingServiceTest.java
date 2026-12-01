package com.karan.trueup.reconciliation;

import com.karan.trueup.common.exception.BadRequestException;
import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.ledger.Account;
import com.karan.trueup.ledger.AccountRepository;
import com.karan.trueup.ledger.AccountType;
import com.karan.trueup.ledger.Direction;
import com.karan.trueup.ledger.JournalEntry;
import com.karan.trueup.ledger.LedgerService;
import com.karan.trueup.ledger.PostEntryCommand;
import com.karan.trueup.reconciliation.ClearingQueries.ClearingTotals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClearingServiceTest {

    private static final LocalDate DAY = LocalDate.of(2023, 11, 15);

    @Mock
    ClearingQueries queries;

    @Mock
    AccountRepository accountRepository;

    @Mock
    LedgerService ledgerService;

    @Captor
    ArgumentCaptor<PostEntryCommand> commandCaptor;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID entryId = UUID.randomUUID();
    private final Account clearing = account("1100", AccountType.ASSET);
    private final Account fees = account("5000", AccountType.EXPENSE);

    private ClearingService service() {
        return new ClearingService(queries, accountRepository, ledgerService);
    }

    private Account account(String code, AccountType type) {
        Account account = new Account(tenantId, code, code + " account", type, "USD");
        ReflectionTestUtils.setField(account, "id", UUID.randomUUID());
        return account;
    }

    private void clearingExists() {
        when(accountRepository.findByTenantIdAndCode(tenantId, "1100")).thenReturn(Optional.of(clearing));
    }

    private void bothAccountsExist() {
        clearingExists();
        when(accountRepository.findByTenantIdAndCode(tenantId, "5000")).thenReturn(Optional.of(fees));
    }

    private void totals(long debits, long credits) {
        when(queries.totals(tenantId)).thenReturn(new ClearingTotals(debits, credits, DAY));
    }

    private void ledgerAcceptsEntries() {
        JournalEntry entry = new JournalEntry(tenantId, DAY, "posted");
        ReflectionTestUtils.setField(entry, "id", entryId);
        when(ledgerService.postEntry(any())).thenReturn(entry);
    }

    @Test
    void overview_showsWhatIsLeftInClearing_andExplainsIt() {
        clearingExists();
        totals(10000, 9680);

        ClearingResponse response = service().overview(tenantId);

        assertThat(response.currency()).isEqualTo("USD");
        assertThat(response.debitsMinor()).isEqualTo(10000L);
        assertThat(response.creditsMinor()).isEqualTo(9680L);
        assertThat(response.balanceMinor()).isEqualTo(320L);
        assertThat(response.explanation()).contains("Clearing still holds 3.20 USD");
    }

    @Test
    void overview_saysClearingIsEmptyWhenEverythingIsExplained() {
        clearingExists();
        totals(5000, 5000);

        assertThat(service().overview(tenantId).explanation()).contains("Clearing is empty");
    }

    @Test
    void overview_warnsWhenClearingIsBelowZero() {
        clearingExists();
        totals(1000, 1100);

        ClearingResponse response = service().overview(tenantId);

        assertThat(response.balanceMinor()).isEqualTo(-100L);
        assertThat(response.explanation()).contains("below zero").contains("1.00 USD");
    }

    @Test
    void overview_needsAClearingAccount() {
        when(accountRepository.findByTenantIdAndCode(tenantId, "1100")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().overview(tenantId)).isInstanceOf(ConflictException.class);

        verifyNoInteractions(queries);
    }

    @Test
    void recordFees_movesTheAmountFromClearingToProcessingFees() {
        bothAccountsExist();
        totals(10000, 9680);
        ledgerAcceptsEntries();

        RecordFeesResponse response = service().recordFees(tenantId, 320, null);

        verify(ledgerService).postEntry(commandCaptor.capture());
        PostEntryCommand command = commandCaptor.getValue();
        assertThat(command.entryDate()).isEqualTo(DAY);
        assertThat(command.description()).isEqualTo("Stripe fees");
        assertThat(command.lines()).containsExactly(
                new PostEntryCommand.Line(fees.getId(), Direction.DEBIT, 320),
                new PostEntryCommand.Line(clearing.getId(), Direction.CREDIT, 320));
        assertThat(response.journalEntryId()).isEqualTo(entryId);
        assertThat(response.remainingClearingMinor()).isEqualTo(0L);
    }

    @Test
    void recordFees_canRecordPartOfTheBalance_withTheCallersOwnDescription() {
        bothAccountsExist();
        totals(10000, 9680);
        ledgerAcceptsEntries();

        RecordFeesResponse response = service().recordFees(tenantId, 100, "  Fees for November ");

        verify(ledgerService).postEntry(commandCaptor.capture());
        assertThat(commandCaptor.getValue().description()).isEqualTo("Fees for November");
        assertThat(response.remainingClearingMinor()).isEqualTo(220L);
    }

    @Test
    void recordFees_cannotRecordMoreThanClearingHolds() {
        bothAccountsExist();
        totals(10000, 9680);

        assertThatThrownBy(() -> service().recordFees(tenantId, 321, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("3.20 USD")
                .hasMessageContaining("3.21 USD");

        verifyNoInteractions(ledgerService);
    }

    @Test
    void recordFees_refusesZeroAndNegativeAmounts_beforeLookingAnythingUp() {
        assertThatThrownBy(() -> service().recordFees(tenantId, 0, null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service().recordFees(tenantId, -5, null)).isInstanceOf(BadRequestException.class);

        verifyNoInteractions(accountRepository, queries, ledgerService);
    }

    @Test
    void recordFees_needsAProcessingFeesAccount() {
        clearingExists();
        when(accountRepository.findByTenantIdAndCode(tenantId, "5000")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().recordFees(tenantId, 100, null)).isInstanceOf(ConflictException.class);

        verifyNoInteractions(queries, ledgerService);
    }
}