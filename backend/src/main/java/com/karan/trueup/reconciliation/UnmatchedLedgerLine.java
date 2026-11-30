package com.karan.trueup.reconciliation;

import java.time.LocalDate;
import java.util.UUID;

public record UnmatchedLedgerLine(UUID id, LocalDate date, String description,
                                  long amountMinor, String reason, String explanation) {
}