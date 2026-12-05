
package com.spiceroute.feedback.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.spiceroute.feedback.repository.RefreshTokenRepository;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RefreshTokenRepositoryIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RefreshTokenRepository refreshTokens;

    @Test
    void consumeIfUnusedAtomicallyConsumesRefreshTokenOnlyOnce() {
        UUID userId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();

        String email = "refresh-test-" + userId + "@example.com";
        String tokenHash = "a".repeat(64);

        jdbc.update(
                """
                INSERT INTO users
                    (id, name, email, password_hash, role)
                VALUES (?, ?, ?, ?, ?)
                """,
                userId,
                "Refresh Test User",
                email,
                "test-password-hash",
                "SUPER_ADMIN"
        );

        jdbc.update(
                """
                INSERT INTO refresh_tokens
                    (id, token_hash, user_id, expires_at, used)
                VALUES (?, ?, ?, ?, false)
                """,
                tokenId,
                tokenHash,
                userId,
                java.sql.Timestamp.from(Instant.now().plusSeconds(3600))
        );

        int firstAttempt = refreshTokens.consumeIfUnused(tokenId);

        assertEquals(1, firstAttempt,
                "The first attempt should consume the unused token.");

        Boolean usedAfterFirstAttempt = jdbc.queryForObject(
                "SELECT used FROM refresh_tokens WHERE id = ?",
                Boolean.class,
                tokenId
        );

        assertEquals(true, usedAfterFirstAttempt,
                "The database should mark the token as used.");

        int secondAttempt = refreshTokens.consumeIfUnused(tokenId);

        assertEquals(0, secondAttempt,
                "A previously consumed token must not be consumed again.");
    }
}
