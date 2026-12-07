package com.karan.trueup.reconciliation;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A suggestion for one unmatched bank line. It is only ever a suggestion: nothing is written until
 * a person presses Record.
 *
 * @param source      HISTORY when it comes from this business's own earlier decisions (no AI involved),
 *                    AI when a model proposed it
 * @param newAccount  set instead of accountCode when no existing account fits and a new one is proposed
 * @param description a tidier description for the books, if the model offered one
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AccountSuggestionResponse(boolean available, String accountCode, String accountName,
                                        String confidence, String reason, String message,
                                        String source, NewAccount newAccount, String description) {

    public static final String SOURCE_HISTORY = "HISTORY";
    public static final String SOURCE_AI = "AI";

    /** An account that does not exist yet. A person creates it with one click, or ignores the idea. */
    public record NewAccount(String code, String name, String type) {
    }

    static AccountSuggestionResponse unavailable(String message) {
        return new AccountSuggestionResponse(false, null, null, null, null, message, null, null, null);
    }
}
