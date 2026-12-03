package com.karan.trueup.reconciliation;

public record AccountSuggestionResponse(boolean available, String accountCode, String accountName,
                                        String confidence, String reason, String message) {

    static AccountSuggestionResponse unavailable(String message) {
        return new AccountSuggestionResponse(false, null, null, null, null, message);
    }
}