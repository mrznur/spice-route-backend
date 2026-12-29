package com.spiceroute.feedback.feedback;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class FeedbackStatsRepositoryIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FeedbackStatsRepository repository;

    private UUID restaurantA;
    private UUID restaurantB;
    private UUID branchA;
    private UUID branchA2;
    private UUID branchB;

    @BeforeEach
    void setUp() {
        restaurantA = UUID.randomUUID();
        restaurantB = UUID.randomUUID();
        branchA = UUID.randomUUID();
        branchA2 = UUID.randomUUID();
        branchB = UUID.randomUUID();

        UUID tableA = UUID.randomUUID();
        UUID tableA2 = UUID.randomUUID();
        UUID tableB = UUID.randomUUID();

        insertRestaurant(restaurantA, "feedback-stats-a");
        insertRestaurant(restaurantB, "feedback-stats-b");
        insertBranch(branchA, restaurantA, "Feedback Stats A");
        insertBranch(branchA2, restaurantA, "Feedback Stats A2");
        insertBranch(branchB, restaurantB, "Feedback Stats B");
        insertTable(tableA, restaurantA, branchA);
        insertTable(tableA2, restaurantA, branchA2);
        insertTable(tableB, restaurantB, branchB);

        insertFeedback(restaurantA, branchA, tableA, 5);
        insertFeedback(restaurantA, branchA, tableA, 4);
        insertFeedback(restaurantA, branchA2, tableA2, 2);
        insertFeedback(restaurantB, branchB, tableB, 1);
    }

    @Test
    void ownerStatsAreLimitedToTheirRestaurant() {
        FeedbackStatsResponse stats = repository.aggregate(restaurantA, false, null, null);

        assertEquals(3, stats.totalFeedback());
        assertEquals(11.0 / 3.0, stats.averageRating(), 0.0001);
        assertEquals(1, stats.fiveStar());
        assertEquals(1, stats.fourStar());
        assertEquals(0, stats.threeStar());
        assertEquals(1, stats.twoStar());
        assertEquals(0, stats.oneStar());
    }

    @Test
    void branchFilterLimitsTheAggregate() {
        FeedbackStatsResponse stats = repository.aggregate(restaurantA, false, branchA, null);

        assertEquals(2, stats.totalFeedback());
        assertEquals(4.5, stats.averageRating(), 0.0001);
        assertEquals(1, stats.fiveStar());
        assertEquals(1, stats.fourStar());
    }

    @Test
    void managerScopeLimitsTheAggregateToAssignedBranches() {
        FeedbackStatsResponse stats = repository.aggregate(
                restaurantA, false, null, Set.of(branchA2));

        assertEquals(1, stats.totalFeedback());
        assertEquals(2.0, stats.averageRating(), 0.0001);
        assertEquals(1, stats.twoStar());
        assertEquals(0, stats.oneStar());
    }

    @Test
    void platformWideStatsIncludeAllRestaurants() {
        FeedbackStatsResponse stats = repository.aggregate(null, true, null, null);

        assertEquals(4, stats.totalFeedback());
        assertEquals(3.0, stats.averageRating(), 0.0001);
        assertEquals(1, stats.fiveStar());
        assertEquals(1, stats.fourStar());
        assertEquals(1, stats.twoStar());
        assertEquals(1, stats.oneStar());
    }

    @Test
    void emptyBranchScopeReturnsZeroStats() {
        FeedbackStatsResponse stats = repository.aggregate(restaurantA, false, null, Set.of());

        assertEquals(0, stats.totalFeedback());
        assertNull(stats.averageRating());
    }

    private void insertRestaurant(UUID id, String slug) {
        jdbc.update("""
                INSERT INTO restaurants (id, name, slug, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """, id, "Feedback Stats Test", slug + "-" + id);
    }

    private void insertBranch(UUID id, UUID restaurantId, String name) {
        jdbc.update("""
                INSERT INTO branches (id, restaurant_id, name, is_active)
                VALUES (?, ?, ?, TRUE)
                """, id, restaurantId, name);
    }

    private void insertTable(UUID id, UUID restaurantId, UUID branchId) {
        jdbc.update("""
                INSERT INTO tables
                    (id, restaurant_id, branch_id, label, qr_token, is_active)
                VALUES (?, ?, ?, 'Feedback Stats Table', ?, TRUE)
                """, id, restaurantId, branchId,
                UUID.randomUUID().toString().replace("-", ""));
    }

    private void insertFeedback(UUID restaurantId, UUID branchId, UUID tableId, int rating) {
        jdbc.update("""
                INSERT INTO feedbacks
                    (id, restaurant_id, branch_id, table_id, rating,
                     is_anonymous, language)
                VALUES (?, ?, ?, ?, ?, FALSE, 'en')
                """, UUID.randomUUID(), restaurantId, branchId, tableId, rating);
    }
}
