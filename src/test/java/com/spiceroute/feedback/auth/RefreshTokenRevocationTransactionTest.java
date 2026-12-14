
package com.spiceroute.feedback.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class RefreshTokenRevocationTransactionTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RefreshTokenRevocationService revocationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void securityRevocationSurvivesOuterTransactionRollback() {
        UUID userId = UUID.randomUUID();
        String email = "revocation-test-" + userId + "@example.com";

        jdbc.update(
                """
                INSERT INTO users
                    (id, name, email, password_hash, role)
                VALUES (?, ?, ?, ?, ?)
                """,
                userId,
                "Revocation Test User",
                email,
                "test-password-hash",
                "SUPER_ADMIN"
        );

        try {
            for (int i = 0; i < 2; i++) {
                jdbc.update(
                        """
                        INSERT INTO refresh_tokens
                            (id, token_hash, user_id, expires_at, used)
                        VALUES (?, ?, ?, ?, false)
                        """,
                        UUID.randomUUID(),
                        UUID.randomUUID().toString().replace("-", "")
                                + UUID.randomUUID().toString().replace("-", ""),
                        userId,
                        java.sql.Timestamp.from(
                                Instant.now().plusSeconds(3600)
                        )
                );
            }

            TransactionTemplate transaction =
                    new TransactionTemplate(transactionManager);

            transaction.executeWithoutResult(status -> {
                revocationService.revokeAllForUserSecurity(userId);
                status.setRollbackOnly();
            });

            Integer revokedCount = jdbc.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM refresh_tokens
                    WHERE user_id = ?
                      AND used = true
                    """,
                    Integer.class,
                    userId
            );

            assertEquals(2, revokedCount,
                    "Security revocation must survive outer transaction rollback.");

        } finally {
            jdbc.update(
                    "DELETE FROM users WHERE id = ?",
                    userId
            );
        }
    }
}
