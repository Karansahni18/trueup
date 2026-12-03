package com.karan.trueup.reconciliation;

import com.karan.trueup.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/reconciliation/exceptions/bank")
public class AccountSuggestionController {

    private final AccountSuggestionService service;

    public AccountSuggestionController(AccountSuggestionService service) {
        this.service = service;
    }

    @GetMapping("/{bankTransactionId}/suggestion")
    public AccountSuggestionResponse suggestion(@AuthenticationPrincipal AuthenticatedUser user,
                                                @PathVariable UUID bankTransactionId) {
        return service.suggest(user.tenantId(), bankTransactionId);
    }
}