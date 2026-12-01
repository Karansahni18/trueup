package com.karan.trueup.reconciliation;

import java.util.UUID;

public record RecordFeesResponse(UUID journalEntryId, long remainingClearingMinor) {
}