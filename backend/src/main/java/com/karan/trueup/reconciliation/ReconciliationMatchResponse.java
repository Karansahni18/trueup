package com.karan.trueup.reconciliation;

import java.time.LocalDate;
import java.util.UUID;

public record ReconciliationMatchResponse(UUID id, UUID bankTransactionId, UUID journalLineId,
                                          LocalDate bankDate, String bankDescription, long amountMinor,
                                          LocalDate ledgerDate, String ledgerDescription,
                                          String rule, int confidence) {
}