
package com.spiceroute.feedback.repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.domain.Specification;

import com.spiceroute.feedback.domain.Feedback;

import jakarta.persistence.criteria.Predicate;

public final class FeedbackSpecs {

    private FeedbackSpecs() {
        // Utility class
    }

    public static Specification<Feedback> searchAllBranches(
            UUID restaurantId,
            UUID branchId,
            UUID tableId,
            Short minRating,
            Short maxRating,
            String language,
            Instant from,
            Instant toExclusive
    ) {
        return search(
                restaurantId, null, branchId, tableId,
                minRating, maxRating, language, from, toExclusive
        );
    }

    /**
     * Platform-wide search. Use only after SUPER_ADMIN authorization.
     */
    public static Specification<Feedback> searchPlatformWide(
            UUID branchId,
            UUID tableId,
            Short minRating,
            Short maxRating,
            String language,
            Instant from,
            Instant toExclusive
    ) {
        return build(
                null, null, branchId, tableId,
                minRating, maxRating, language, from, toExclusive,
                false
        );
    }

    /**
     * Tenant-scoped search.
     *
     * allowedBranchIds:
     * null      -> All branches within the restaurant
     * empty     -> No branches
     * non-empty -> Only authorized branches
     */
    public static Specification<Feedback> search(
            UUID restaurantId,
            Set<UUID> allowedBranchIds,
            UUID branchId,
            UUID tableId,
            Short minRating,
            Short maxRating,
            String language,
            Instant from,
            Instant toExclusive
    ) {
        return build(
                restaurantId, allowedBranchIds, branchId, tableId,
                minRating, maxRating, language, from, toExclusive,
                true
        );
    }

    private static Specification<Feedback> build(
            UUID restaurantId,
            Set<UUID> allowedBranchIds,
            UUID branchId,
            UUID tableId,
            Short minRating,
            Short maxRating,
            String language,
            Instant from,
            Instant toExclusive,
            boolean filterRestaurant
    ) {
        return (root, query, cb) -> {
            var predicates = new ArrayList<Predicate>();

            if (filterRestaurant) {
                predicates.add(
                        cb.equal(root.get("restaurantId"), restaurantId)
                );
            }

            if (allowedBranchIds != null) {
                if (allowedBranchIds.isEmpty()) {
                    predicates.add(cb.disjunction());
                } else {
                    predicates.add(
                            root.get("branchId").in(allowedBranchIds)
                    );
                }
            }

            if (branchId != null) {
                predicates.add(
                        cb.equal(root.get("branchId"), branchId)
                );
            }

            if (tableId != null) {
                predicates.add(
                        cb.equal(root.get("tableId"), tableId)
                );
            }

            if (minRating != null) {
                predicates.add(
                        cb.greaterThanOrEqualTo(
                                root.get("rating"), minRating)
                );
            }

            if (maxRating != null) {
                predicates.add(
                        cb.lessThanOrEqualTo(
                                root.get("rating"), maxRating)
                );
            }

            if (language != null && !language.isBlank()) {
                predicates.add(
                        cb.equal(
                                root.get("language"),
                                language.toLowerCase()
                        )
                );
            }

            if (from != null) {
                predicates.add(
                        cb.greaterThanOrEqualTo(
                                root.get("createdAt"), from)
                );
            }

            if (toExclusive != null) {
                predicates.add(
                        cb.lessThan(
                                root.get("createdAt"), toExclusive)
                );
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
