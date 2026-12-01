package com.karan.trueup.reconciliation;

import com.karan.trueup.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/reconciliation")
public class ReconciliationController {

    private final ReconciliationService service;
    private final ExceptionResolutionService resolutionService;

    public ReconciliationController(ReconciliationService service, ExceptionResolutionService resolutionService) {
        this.service = service;
        this.resolutionService = resolutionService;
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

    @PostMapping("/exceptions/bank/{bankTransactionId}/record")
    public ResponseEntity<RecordBankTransactionResponse> recordBankTransaction(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID bankTransactionId,
            @Valid @RequestBody RecordBankTransactionRequest request) {
        RecordBankTransactionResponse response = resolutionService.recordBankTransaction(
                user.tenantId(), bankTransactionId, request.accountCode(), request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}