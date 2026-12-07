package com.karan.trueup.reconciliation;

import com.karan.trueup.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/reconciliation/exceptions")
public class AccountSuggestionController {

    public record BulkSuggestionRequest(
            @NotEmpty @Size(max = AccountSuggestionService.MAX_BULK) List<UUID> bankTransactionIds) {
    }

    private final AccountSuggestionService service;

    public AccountSuggestionController(AccountSuggestionService service) {
        this.service = service;
    }

    @GetMapping("/bank/{bankTransactionId}/suggestion")
    public AccountSuggestionResponse suggestion(@AuthenticationPrincipal AuthenticatedUser user,
                                                @PathVariable UUID bankTransactionId) {
        return service.suggest(user.tenantId(), bankTransactionId);
    }

    /** Suggestions for many unmatched lines in one go, keyed by bank line id. Still only suggestions. */
    @PostMapping("/suggestions")
    public Map<UUID, AccountSuggestionResponse> suggestions(@AuthenticationPrincipal AuthenticatedUser user,
                                                            @Valid @RequestBody BulkSuggestionRequest request) {
        return service.suggestAll(user.tenantId(), request.bankTransactionIds());
    }
}
