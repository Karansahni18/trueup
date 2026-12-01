package com.karan.trueup.reconciliation;

import com.karan.trueup.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reconciliation/clearing")
public class ClearingController {

    private final ClearingService service;

    public ClearingController(ClearingService service) {
        this.service = service;
    }

    @GetMapping
    public ClearingResponse overview(@AuthenticationPrincipal AuthenticatedUser user) {
        return service.overview(user.tenantId());
    }

    @PostMapping("/fees")
    public ResponseEntity<RecordFeesResponse> recordFees(@AuthenticationPrincipal AuthenticatedUser user,
                                                         @Valid @RequestBody RecordFeesRequest request) {
        RecordFeesResponse response = service.recordFees(user.tenantId(), request.amountMinor(), request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}