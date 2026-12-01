package com.karan.trueup.reconciliation;

import java.util.UUID;

public record RecordBankTransactionResponse(UUID journalEntryId, UUID matchId,
                                            String accountCode, String description) {
}