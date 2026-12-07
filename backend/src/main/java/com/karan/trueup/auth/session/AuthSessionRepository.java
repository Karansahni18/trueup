package com.karan.trueup.auth.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {

    /** Locks the row, so two requests carrying the same token are handled one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AuthSession s where s.tokenHash = :hash or s.previousTokenHash = :hash")
    List<AuthSession> findForRefresh(@Param("hash") String hash);

    Optional<AuthSession> findByTokenHash(String tokenHash);

    Optional<AuthSession> findByIdAndUserId(UUID id, UUID userId);

    @Query("select (count(s) > 0) from AuthSession s where s.id = :id and s.revokedAt is null and s.expiresAt > :now")
    boolean isActive(@Param("id") UUID id, @Param("now") Instant now);

    @Query("select s from AuthSession s where s.userId = :userId and s.revokedAt is null and s.expiresAt > :now "
            + "order by s.lastUsedAt desc")
    List<AuthSession> findActive(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying
    @Query("update AuthSession s set s.revokedAt = :now, s.revokedReason = :reason "
            + "where s.userId = :userId and s.revokedAt is null")
    int revokeAll(@Param("userId") UUID userId, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying
    @Query("update AuthSession s set s.revokedAt = :now, s.revokedReason = :reason "
            + "where s.userId = :userId and s.revokedAt is null and s.id <> :keep")
    int revokeAllExcept(@Param("userId") UUID userId, @Param("keep") UUID keep,
                        @Param("now") Instant now, @Param("reason") String reason);
}
