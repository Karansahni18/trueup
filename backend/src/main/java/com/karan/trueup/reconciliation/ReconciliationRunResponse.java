package com.karan.trueup.reconciliation;

public record ReconciliationRunResponse(int matchesCreated, int unmatchedBankTransactions, int unmatchedLedgerLines) {
}