package com.karan.trueup.reconciliation;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record RecordFeesRequest(@Positive long amountMinor, @Size(max = 400) String description) {
}