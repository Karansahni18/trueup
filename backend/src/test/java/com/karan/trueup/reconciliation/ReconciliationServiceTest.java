package com.karan.trueup.reconciliation;

import com.karan.trueup.common.exception.ConflictException;
import com.karan.trueup.reconciliation.ReconciliationMatcher.BankItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.LedgerItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.MatchRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationServiceTest {

    @Mock
    ReconciliationQueries queries;

    @Mock
    ReconciliationMatchRepository matchRepository;

    @Captor
    ArgumentCaptor<List<ReconciliationMatch>> matchesCaptor;

    ReconciliationService service;

    private final UUID tenantId = UUID.randomUUID();
    private final LocalDate day = LocalDate.of(2026, 11, 15);

    @BeforeEach
    void setUp() {
        service = new ReconciliationService(queries, matchRepository, new ReconciliationMatcher(3));
    }

    private BankItem bankLine(String description, long amount, String reference) {
        return new BankItem(UUID.randomUUID(), day, amount, description, reference);
    }

    private LedgerItem ledgerLine(String description, long amount) {
        return new LedgerItem(UUID.randomUUID(), day, amount, description);
    }

    @Test
    void savesOneMatchForEveryPair() {
        BankItem bank = bankLine("STRIPE TRANSFER", 9680, "po_demo");
        LedgerItem ledger = ledgerLine("Stripe payout po_demo", 9680);
        when(queries.unmatchedBankItems(tenantId)).thenReturn(List.of(bank));
        when(queries.unmatchedLedgerItems(tenantId)).thenReturn(List.of(ledger));

        ReconciliationRunResponse response = service.run(tenantId);

        assertThat(response).isEqualTo(new ReconciliationRunResponse(1, 0, 0));
        verify(matchRepository).saveAllAndFlush(matchesCaptor.capture());
        assertThat(matchesCaptor.getValue()).hasSize(1);
        ReconciliationMatch saved = matchesCaptor.getValue().get(0);
        assertThat(saved.getTenantId()).isEqualTo(tenantId);
        assertThat(saved.getBankTransactionId()).isEqualTo(bank.id());
        assertThat(saved.getJournalLineId()).isEqualTo(ledger.id());
        assertThat(saved.getRule()).isEqualTo(MatchRule.REFERENCE);
        assertThat(saved.getConfidence()).isEqualTo(100);
    }

    @Test
    void countsWhatIsLeftOver_andSavesNothingWhenThereIsNoPair() {
        when(queries.unmatchedBankItems(tenantId)).thenReturn(List.of(
                bankLine("OFFICE SUPPLIES", -4520, null), bankLine("BANK FEE", -300, null)));
        when(queries.unmatchedLedgerItems(tenantId)).thenReturn(List.of());

        ReconciliationRunResponse response = service.run(tenantId);

        assertThat(response).isEqualTo(new ReconciliationRunResponse(0, 2, 0));
        verify(matchRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void nothingToDo_givesAnEmptyAnswer() {
        when(queries.unmatchedBankItems(tenantId)).thenReturn(List.of());
        when(queries.unmatchedLedgerItems(tenantId)).thenReturn(List.of());

        assertThat(service.run(tenantId)).isEqualTo(new ReconciliationRunResponse(0, 0, 0));
        verify(matchRepository, never()).saveAllAndFlush(any());
    }

    @Test
    void aClashWithAnotherRun_becomesAConflict() {
        when(queries.unmatchedBankItems(tenantId)).thenReturn(List.of(bankLine("STRIPE TRANSFER", 9680, "po_demo")));
        when(queries.unmatchedLedgerItems(tenantId)).thenReturn(List.of(ledgerLine("Stripe payout po_demo", 9680)));
        when(matchRepository.saveAllAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> service.run(tenantId)).isInstanceOf(ConflictException.class);
    }
}