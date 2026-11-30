package com.karan.trueup.reconciliation;

import com.karan.trueup.reconciliation.ReconciliationMatcher.BankItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.LedgerItem;
import com.karan.trueup.reconciliation.ReconciliationMatcher.UnmatchedReason;

import java.math.BigDecimal;
import java.util.Currency;

/** Plain-English explanations for lines that could not be matched. Fixed rules, no AI, always available. */
public final class ExceptionExplainer {

    private ExceptionExplainer() {
    }

    public static String explainBank(BankItem item, UnmatchedReason reason, String currency, int toleranceDays) {
        String money = money(item.amountMinor(), currency);
        if (reason == UnmatchedReason.AMBIGUOUS) {
            return "More than one entry in your books could match this bank line of " + money
                    + " (same amount, within " + toleranceDays + " days), so it was left for a person to decide.";
        }
        if (item.amountMinor() < 0) {
            return "The bank shows " + money + " leaving your account on " + item.date()
                    + ", but nothing in your books has this amount within " + toleranceDays
                    + " days. It may be an expense, fee or transfer that has not been recorded yet.";
        }
        return "The bank shows " + money + " arriving in your account on " + item.date()
                + ", but nothing in your books has this amount within " + toleranceDays
                + " days. It may be income that has not been recorded yet.";
    }

    public static String explainLedger(LedgerItem item, UnmatchedReason reason, String currency, int toleranceDays) {
        String money = money(item.amountMinor(), currency);
        if (reason == UnmatchedReason.AMBIGUOUS) {
            return "Your books show " + money + " on " + item.date()
                    + ", and more than one bank line could match it (same amount, within " + toleranceDays
                    + " days), so it was left for a person to decide.";
        }
        if (item.amountMinor() > 0) {
            return "Your books show " + money + " arriving in the bank on " + item.date()
                    + ", but the bank statement has no line with this amount within " + toleranceDays
                    + " days. The money may be late, or the statement may not be uploaded yet.";
        }
        return "Your books show " + money + " leaving the bank on " + item.date()
                + ", but the bank statement has no line with this amount within " + toleranceDays
                + " days. The payment may still be pending, or the statement may not be uploaded yet.";
    }

    /** 4520 with 2 decimals becomes "45.20 USD". The sign is dropped, the sentence says the direction. */
    static String money(long amountMinor, String currency) {
        int digits = Currency.getInstance(currency).getDefaultFractionDigits();
        return BigDecimal.valueOf(Math.abs(amountMinor), digits).toPlainString() + " " + currency;
    }
}