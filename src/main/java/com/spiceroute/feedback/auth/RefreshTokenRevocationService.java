
package com.spiceroute.feedback.auth;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.spiceroute.feedback.repository.RefreshTokenRepository;

@Service
public class RefreshTokenRevocationService {

    private final RefreshTokenRepository refreshTokens;

    public RefreshTokenRevocationService(
            RefreshTokenRepository refreshTokens
    ) {
        this.refreshTokens = refreshTokens;
    }

    /**
     * Revoke all refresh tokens for a user within the caller's transaction.
     * Use for password reset flows where revocation should be atomic with the password change.
     */
    @Transactional
    public void revokeAllForUser(UUID userId) {
        refreshTokens.revokeAllForUser(userId);
    }

    /**
     * Revoke all refresh tokens for a user in a NEW transaction that commits immediately.
     * Use for security-critical revocation (e.g., refresh token reuse detection) where
     * revocation MUST survive even if the surrounding transaction rolls back.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeAllForUserSecurity(UUID userId) {
        refreshTokens.revokeAllForUser(userId);
    }
}
