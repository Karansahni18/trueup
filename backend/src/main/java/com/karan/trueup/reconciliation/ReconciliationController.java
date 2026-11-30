package com.karan.trueup.reconciliation;

import com.karan.trueup.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reconciliation")
public class ReconciliationController {

    private final ReconciliationService service;

    public ReconciliationController(ReconciliationService service) {
        this.service = service;
    }

    @PostMapping("/run")
    public ReconciliationRunResponse run(@AuthenticationPrincipal AuthenticatedUser user) {
        return service.run(user.tenantId());
    }

    @GetMapping("/matches")
    public List<ReconciliationMatchResponse> matches(@AuthenticationPrincipal AuthenticatedUser user) {
        return service.matches(user.tenantId());
    }

    @GetMapping("/exceptions")
    public ReconciliationExceptionsResponse exceptions(@AuthenticationPrincipal AuthenticatedUser user) {
        return service.exceptions(user.tenantId());
    }
}