package com.spiceroute.feedback.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.spiceroute.feedback.domain.RefreshToken;

public interface RefreshTokenRepository
        extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * Find unused, unexpired refresh tokens for a user's active sessions.
     */
    @Query("""
        SELECT t FROM RefreshToken t
        WHERE t.userId = :userId
          AND t.used = false
          AND t.expiresAt > :now
        ORDER BY t.createdAt DESC
        """)
    List<RefreshToken> findActiveSessionsByUserId(
            @Param("userId") UUID userId,
            @Param("now") Instant now
    );

    /**
     * Delete tokens that expired before the given cutoff.
     */
    @Modifying
    @Query("DELETE FROM RefreshToken t WHERE t.expiresAt < :cutoff")
    void deleteExpiredBefore(@Param("cutoff") Instant cutoff);

    /**
     * Invalidate all unused refresh tokens belonging to a user.
     */
    @Modifying
    @Query("""
        UPDATE RefreshToken t
        SET t.used = true
        WHERE t.userId = :userId
          AND t.used = false
        """)
    void revokeAllForUser(@Param("userId") UUID userId);

    /**
     * Revoke all active sessions except the current refresh token.
     */
    @Modifying
    @Query("""
        UPDATE RefreshToken t
        SET t.used = true
        WHERE t.userId = :userId
          AND t.tokenHash <> :currentTokenHash
          AND t.used = false
          AND t.expiresAt > :now
        """)
    int revokeOtherSessions(
            @Param("userId") UUID userId,
            @Param("currentTokenHash") String currentTokenHash,
            @Param("now") Instant now
    );

    /**
     * Atomically consume a refresh token only if it has not already been used.
     *
     * @return 1 if the token was consumed, otherwise 0.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE RefreshToken t
        SET t.used = true
        WHERE t.id = :id
          AND t.used = false
        """)
    int consumeIfUnused(@Param("id") UUID id);
}
