package com.karan.trueup.reconciliation;

import com.karan.trueup.reconciliation.ReconciliationMatcher.BankItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.LedgerItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReconciliationExceptionsServiceTest {

    @Mock
    ReconciliationQueries queries;

    @Mock
    ReconciliationMatchRepository matchRepository;

    ReconciliationService service;

    private final UUID tenantId = UUID.randomUUID();
    private final LocalDate day = LocalDate.of(2023, 11, 15);

    @BeforeEach
    void setUp() {
        service = new ReconciliationService(queries, matchRepository, new ReconciliationMatcher(3));
    }

    @Test
    void listsWhatCouldNotBePaired_withReasonAndExplanation_andSkipsWhatWouldMatch() {
        BankItem matchable = new BankItem(UUID.randomUUID(), day, 9680, "STRIPE TRANSFER", "po_demo");
        BankItem fee = new BankItem(UUID.randomUUID(), day.plusDays(2), -300, "BANK FEE", null);
        LedgerItem payout = new LedgerItem(UUID.randomUUID(), day, 9680, "Stripe payout po_demo");
        when(queries.unmatchedBankItems(tenantId)).thenReturn(List.of(matchable, fee));
        when(queries.unmatchedLedgerItems(tenantId)).thenReturn(List.of(payout));
        when(queries.bankCurrency(tenantId)).thenReturn(Optional.of("USD"));

        ReconciliationExceptionsResponse response = service.exceptions(tenantId);

        assertThat(response.currency()).isEqualTo("USD");
        assertThat(response.ledgerLines()).isEmpty();
        assertThat(response.bankTransactions()).hasSize(1);
        UnmatchedBankLine line = response.bankTransactions().get(0);
        assertThat(line.id()).isEqualTo(fee.id());
        assertThat(line.description()).isEqualTo("BANK FEE");
        assertThat(line.amountMinor()).isEqualTo(-300L);
        assertThat(line.reason()).isEqualTo("NO_CANDIDATE");
        assertThat(line.explanation()).contains("3.00 USD").contains("leaving your account");
    }

    @Test
    void ledgerLinesWithoutABankLine_areListedToo() {
        LedgerItem lonely = new LedgerItem(UUID.randomUUID(), day, 5000, "Sale");
        when(queries.unmatchedBankItems(tenantId)).thenReturn(List.of());
        when(queries.unmatchedLedgerItems(tenantId)).thenReturn(List.of(lonely));
        when(queries.bankCurrency(tenantId)).thenReturn(Optional.of("USD"));

        ReconciliationExceptionsResponse response = service.exceptions(tenantId);

        assertThat(response.bankTransactions()).isEmpty();
        assertThat(response.ledgerLines()).hasSize(1);
        assertThat(response.ledgerLines().get(0).reason()).isEqualTo("NO_CANDIDATE");
        assertThat(response.ledgerLines().get(0).explanation()).contains("50.00 USD").contains("arriving in the bank");
    }
}