
package com.spiceroute.feedback.repository;

import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByRole(Role role);

    List<User> findByRestaurantIdAndRoleOrderByNameAsc(
            UUID restaurantId, Role role);

    Optional<User> findByIdAndRestaurantIdAndRole(
            UUID id, UUID restaurantId, Role role);

    List<User> findAllByRoleOrderByNameAsc(Role role);

    Optional<User> findByIdAndRole(UUID id, Role role);
    long countByRestaurantIdAndRoleAndActiveTrue(UUID restaurantId, Role role);
    long countByRoleAndActiveTrue(Role role);

    Optional<User> findByVerificationTokenHash(String tokenHash);

    Optional<User> findByResetTokenHash(String tokenHash);

    /**
     * Atomically consume a password reset token only if it matches, has not expired,
     * and has not already been consumed.
     *
     * @return 1 if the token was consumed, otherwise 0.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE User u
        SET u.resetTokenHash = null,
            u.resetTokenExpiresAt = null
        WHERE u.resetTokenHash = :tokenHash
          AND u.resetTokenExpiresAt IS NOT NULL
          AND u.resetTokenExpiresAt > :now
          AND u.resetTokenHash IS NOT NULL
        """)
    int consumeResetToken(@Param("tokenHash") String tokenHash, @Param("now") Instant now);
}
