package com.spendwise.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public final class AuthRepositories {

    private AuthRepositories() {}

    public interface EmailTokenRepository extends JpaRepository<EmailToken, UUID> {
        Optional<EmailToken> findByTokenHash(String tokenHash);

        @Modifying
        @Query("update EmailToken t set t.usedAt = :now where t.userId = :userId and t.purpose = :purpose and t.usedAt is null")
        int invalidateAll(@Param("userId") UUID userId, @Param("purpose") String purpose, @Param("now") Instant now);
    }

    public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
        Optional<RefreshToken> findByTokenHash(String tokenHash);

        @Modifying
        @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
        int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);

        @Modifying
        @Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null")
        int revokeAllForUser(@Param("userId") UUID userId, @Param("now") Instant now);

        @Modifying
        @Query("delete from RefreshToken t where t.expiresAt < :before")
        int deleteExpired(@Param("before") Instant before);
    }
}
