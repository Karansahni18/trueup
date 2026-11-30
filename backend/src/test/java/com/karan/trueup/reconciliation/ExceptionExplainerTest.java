package com.karan.trueup.reconciliation;

import com.karan.trueup.reconciliation.ReconciliationMatcher.BankItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.LedgerItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.UnmatchedReason;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ExceptionExplainerTest {

    private static final LocalDate DAY = LocalDate.of(2023, 11, 16);

    private static BankItem bank(long amount) {
        return new BankItem(UUID.randomUUID(), DAY, amount, "OFFICE SUPPLIES", null);
    }

    private static LedgerItem ledger(long amount) {
        return new LedgerItem(UUID.randomUUID(), DAY, amount, "Stripe payout");
    }

    @Test
    void bankMoneyOutWithNoPartner_pointsToAnUnrecordedExpense() {
        String text = ExceptionExplainer.explainBank(bank(-4520), UnmatchedReason.NO_CANDIDATE, "USD", 3);

        assertThat(text).contains("45.20 USD").contains("leaving your account").contains("2023-11-16")
                .contains("within 3 days").contains("not been recorded yet");
    }

    @Test
    void bankMoneyInWithNoPartner_pointsToUnrecordedIncome() {
        String text = ExceptionExplainer.explainBank(bank(9680), UnmatchedReason.NO_CANDIDATE, "USD", 3);

        assertThat(text).contains("96.80 USD").contains("arriving in your account").contains("income");
    }

    @Test
    void bankLineWithSeveralPossiblePartners_saysItWasLeftForAPerson() {
        String text = ExceptionExplainer.explainBank(bank(-500), UnmatchedReason.AMBIGUOUS, "USD", 3);

        assertThat(text).contains("5.00 USD").contains("More than one entry").contains("left for a person");
    }

    @Test
    void ledgerMoneyInWithNoBankLine_saysTheMoneyMayBeLate() {
        String text = ExceptionExplainer.explainLedger(ledger(9680), UnmatchedReason.NO_CANDIDATE, "USD", 3);

        assertThat(text).contains("96.80 USD").contains("arriving in the bank").contains("may be late");
    }

    @Test
    void ledgerMoneyOutWithNoBankLine_saysThePaymentMayBePending() {
        String text = ExceptionExplainer.explainLedger(ledger(-4520), UnmatchedReason.NO_CANDIDATE, "USD", 3);

        assertThat(text).contains("45.20 USD").contains("leaving the bank").contains("still be pending");
    }

    @Test
    void ledgerLineWithSeveralPossibleBankLines_saysItWasLeftForAPerson() {
        String text = ExceptionExplainer.explainLedger(ledger(500), UnmatchedReason.AMBIGUOUS, "USD", 3);

        assertThat(text).contains("more than one bank line").contains("left for a person");
    }

    @Test
    void amountsFollowTheCurrency_andTheWindowFollowsTheSetting() {
        String text = ExceptionExplainer.explainBank(bank(-1500), UnmatchedReason.NO_CANDIDATE, "JPY", 5);

        assertThat(text).contains("1500 JPY").contains("within 5 days");
    }
}