package com.karan.trueup.reconciliation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RecordBankTransactionRequest(
        @NotBlank @Size(max = 30) String accountCode,
        @Size(max = 400) String description) {
}