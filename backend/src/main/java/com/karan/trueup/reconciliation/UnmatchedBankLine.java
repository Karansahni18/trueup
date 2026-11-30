package com.karan.trueup.reconciliation;

import java.time.LocalDate;
import java.util.UUID;

public record UnmatchedBankLine(UUID id, LocalDate date, String description, String reference,
                                long amountMinor, String reason, String explanation) {
}