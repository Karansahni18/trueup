package com.karan.trueup.auth.support;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AuthEventRepository extends JpaRepository<AuthEvent, UUID> {

    List<AuthEvent> findTop30ByUserIdOrderByCreatedAtDesc(UUID userId);
}
