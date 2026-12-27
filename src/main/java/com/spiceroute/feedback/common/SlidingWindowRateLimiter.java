package com.spiceroute.feedback.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicLong;

/**
 * PostgreSQL-backed, cross-instance sliding-window limiter.
 * Only SHA-256 key hashes are stored; raw email addresses and IPs are not.
 * REQUIRES_NEW keeps rate-limit events even when the calling request rolls back.
 */
@Component
public class SlidingWindowRateLimiter {
    private static final int LOGIN_MAX_FAILURES = 10;
    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);
    private static final Duration MAX_RETENTION = Duration.ofDays(7);
    private static final long CLEANUP_INTERVAL = 1000;

    private final JdbcTemplate jdbc;
    private final AtomicLong operations = new AtomicLong();

    public SlidingWindowRateLimiter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryAcquire(String key, int max, Duration window) {
        if (max < 1 || window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Rate limit and window must be positive");
        }
        String hash = hashKey(key);
        Instant now = Instant.now();
        Instant cutoff = now.minus(window);
        lockKey(hash);
        pruneKey(hash, cutoff);
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM rate_limit_events WHERE key_hash = ? AND occurred_at >= ?",
                Long.class, hash, Timestamp.from(cutoff));
        if (count != null && count >= max) {
            cleanupOccasionally(now);
            return false;
        }
        jdbc.update("INSERT INTO rate_limit_events (key_hash, occurred_at) VALUES (?, ?)",
                hash, Timestamp.from(now));
        cleanupOccasionally(now);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String key) {
        String hash = hashKey(key);
        Instant now = Instant.now();
        lockKey(hash);
        pruneKey(hash, now.minus(LOGIN_WINDOW));
        jdbc.update("INSERT INTO rate_limit_events (key_hash, occurred_at) VALUES (?, ?)",
                hash, Timestamp.from(now));
        cleanupOccasionally(now);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean isLockedOut(String key) {
        String hash = hashKey(key);
        Instant now = Instant.now();
        Instant cutoff = now.minus(LOGIN_WINDOW);
        lockKey(hash);
        pruneKey(hash, cutoff);
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM rate_limit_events WHERE key_hash = ? AND occurred_at >= ?",
                Long.class, hash, Timestamp.from(cutoff));
        cleanupOccasionally(now);
        return count != null && count >= LOGIN_MAX_FAILURES;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reset(String key) {
        String hash = hashKey(key);
        lockKey(hash);
        jdbc.update("DELETE FROM rate_limit_events WHERE key_hash = ?", hash);
        cleanupOccasionally(Instant.now());
    }

    private void lockKey(String hash) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                statement -> statement.setString(1, hash),
                resultSet -> {
                    while (resultSet.next()) { /* consume lock result */ }
                    return null;
                });
    }

    private void pruneKey(String hash, Instant cutoff) {
        jdbc.update("DELETE FROM rate_limit_events WHERE key_hash = ? AND occurred_at < ?",
                hash, Timestamp.from(cutoff));
    }

    private void cleanupOccasionally(Instant now) {
        if (operations.incrementAndGet() % CLEANUP_INTERVAL == 0) {
            jdbc.update("DELETE FROM rate_limit_events WHERE occurred_at < ?",
                    Timestamp.from(now.minus(MAX_RETENTION)));
        }
    }

    private static String hashKey(String key) {
        if (key == null || key.isBlank()) throw new IllegalArgumentException("Rate-limit key is required");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
