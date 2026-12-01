package com.karan.trueup.reconciliation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReconciliationMatchRepository extends JpaRepository<ReconciliationMatch, UUID> {

    boolean existsByTenantIdAndBankTransactionId(UUID tenantId, UUID bankTransactionId);
}