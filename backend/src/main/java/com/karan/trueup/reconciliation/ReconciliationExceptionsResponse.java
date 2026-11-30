package com.karan.trueup.reconciliation;

import java.util.List;

public record ReconciliationExceptionsResponse(String currency,
                                               List<UnmatchedBankLine> bankTransactions,
                                               List<UnmatchedLedgerLine> ledgerLines) {
}