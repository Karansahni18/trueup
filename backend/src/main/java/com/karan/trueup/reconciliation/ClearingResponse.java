package com.karan.trueup.reconciliation;

public record ClearingResponse(String currency, long debitsMinor, long creditsMinor,
                               long balanceMinor, String explanation) {
}