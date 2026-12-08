package com.spiceroute.feedback.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.spiceroute.feedback.domain.Feedback;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class FeedbackSpecsIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeedbackRepository feedbacks;

    private UUID restaurantA;
    private UUID restaurantB;

    private UUID branchA1;
    private UUID branchA2;
    private UUID branchB1;

    private UUID tableA1;
    private UUID tableA2;
    private UUID tableB1;

    private UUID feedbackA1;
    private UUID feedbackA2;
    private UUID feedbackB1;

    @BeforeEach
    void setUp() {
        restaurantA = UUID.randomUUID();
        restaurantB = UUID.randomUUID();

        branchA1 = UUID.randomUUID();
        branchA2 = UUID.randomUUID();
        branchB1 = UUID.randomUUID();

        tableA1 = UUID.randomUUID();
        tableA2 = UUID.randomUUID();
        tableB1 = UUID.randomUUID();

        feedbackA1 = UUID.randomUUID();
        feedbackA2 = UUID.randomUUID();
        feedbackB1 = UUID.randomUUID();

        insertRestaurant(restaurantA, "feedback-spec-a");
        insertRestaurant(restaurantB, "feedback-spec-b");

        insertBranch(branchA1, restaurantA, "Branch A1");
        insertBranch(branchA2, restaurantA, "Branch A2");
        insertBranch(branchB1, restaurantB, "Branch B1");

        insertTable(tableA1, restaurantA, branchA1, "A1");
        insertTable(tableA2, restaurantA, branchA2, "A2");
        insertTable(tableB1, restaurantB, branchB1, "B1");

        insertFeedback(feedbackA1, restaurantA, branchA1, tableA1);
        insertFeedback(feedbackA2, restaurantA, branchA2, tableA2);
        insertFeedback(feedbackB1, restaurantB, branchB1, tableB1);
    }

    @Test
    void ownerSearchReturnsOnlyFeedbackFromOwnRestaurant() {
        Set<UUID> result = ids(FeedbackSpecs.search(
                restaurantA,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        ));

        assertEquals(Set.of(feedbackA1, feedbackA2), result);
        assertTrue(!result.contains(feedbackB1));
    }

    @Test
    void managerSearchReturnsOnlyAssignedBranches() {
        Set<UUID> result = ids(FeedbackSpecs.search(
                restaurantA,
                Set.of(branchA1),
                null,
                null,
                null,
                null,
                null,
                null,
                null
        ));

        assertEquals(Set.of(feedbackA1), result);
    }

    @Test
    void managerWithNoAssignedBranchesReceivesNoFeedback() {
        Set<UUID> result = ids(FeedbackSpecs.search(
                restaurantA,
                Set.of(),
                null,
                null,
                null,
                null,
                null,
                null,
                null
        ));

        assertTrue(result.isEmpty());
    }

    @Test
    void foreignBranchFilterCannotBypassTenantRestriction() {
        Set<UUID> result = ids(FeedbackSpecs.search(
                restaurantA,
                null,
                branchB1,
                null,
                null,
                null,
                null,
                null,
                null
        ));

        assertTrue(result.isEmpty());
    }

    @Test
    void foreignTableFilterCannotBypassTenantRestriction() {
        Set<UUID> result = ids(FeedbackSpecs.search(
                restaurantA,
                null,
                null,
                tableB1,
                null,
                null,
                null,
                null,
                null
        ));

        assertTrue(result.isEmpty());
    }

    @Test
    void managerBranchScopeAndRequestedBranchFilterAreIntersected() {
        Set<UUID> result = ids(FeedbackSpecs.search(
                restaurantA,
                Set.of(branchA1),
                branchA2,
                null,
                null,
                null,
                null,
                null,
                null
        ));

        assertTrue(result.isEmpty());
    }

    @Test
    void platformWideSearchCanReturnFeedbackFromBothRestaurants() {
        Set<UUID> result = ids(FeedbackSpecs.searchPlatformWide(
                null,
                null,
                null,
                null,
                null,
                null,
                null
        ));

        assertTrue(
                result.containsAll(Set.of(feedbackA1, feedbackA2, feedbackB1)),
                "Platform-wide search must include feedback from both test restaurants."
        );
    }

    private Set<UUID> ids(
            org.springframework.data.jpa.domain.Specification<Feedback> specification
    ) {
        return feedbacks.findAll(specification)
                .stream()
                .map(Feedback::getId)
                .collect(Collectors.toSet());
    }

    private void insertRestaurant(UUID id, String slug) {
        jdbc.update(
                """
                INSERT INTO restaurants (id, name, slug, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """,
                id,
                "Feedback Specification Test",
                slug + "-" + id
        );
    }

    private void insertBranch(UUID id, UUID restaurantId, String name) {
        jdbc.update(
                """
                INSERT INTO branches (id, restaurant_id, name, is_active)
                VALUES (?, ?, ?, TRUE)
                """,
                id,
                restaurantId,
                name
        );
    }

    private void insertTable(
            UUID id,
            UUID restaurantId,
            UUID branchId,
            String label
    ) {
        jdbc.update(
                """
                INSERT INTO tables
                    (id, restaurant_id, branch_id, label, qr_token, is_active)
                VALUES (?, ?, ?, ?, ?, TRUE)
                """,
                id,
                restaurantId,
                branchId,
                label,
                UUID.randomUUID().toString().replace("-", "")
        );
    }

    private void insertFeedback(
            UUID id,
            UUID restaurantId,
            UUID branchId,
            UUID tableId
    ) {
        jdbc.update(
                """
                INSERT INTO feedbacks
                    (id, restaurant_id, branch_id, table_id, rating,
                     is_anonymous, language)
                VALUES (?, ?, ?, ?, 5, FALSE, 'en')
                """,
                id,
                restaurantId,
                branchId,
                tableId
        );
    }
}
