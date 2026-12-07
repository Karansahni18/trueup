package com.karan.trueup.auth.otp;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, UUID> {

    /** Locks the row, so guesses at one code are counted one at a time and cannot race past the limit. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from OtpChallenge c where c.id = :id")
    Optional<OtpChallenge> findForVerification(@Param("id") UUID id);

    long countByDestinationAndCreatedAtAfter(String destination, Instant after);

    Optional<OtpChallenge> findFirstByDestinationOrderByCreatedAtDesc(String destination);

    /** A new code replaces the older ones for the same phone or email and purpose. */
    @Modifying
    @Query("update OtpChallenge c set c.consumedAt = :now "
            + "where c.destination = :destination and c.purpose = :purpose and c.consumedAt is null")
    int retireOlder(@Param("destination") String destination, @Param("purpose") OtpPurpose purpose,
                    @Param("now") Instant now);

    @Modifying
    @Query("delete from OtpChallenge c where c.createdAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
