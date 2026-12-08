package com.spiceroute.feedback.feedback.analytics;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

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
class AnalyticsRepositoryIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AnalyticsRepository analyticsRepository;

    private UUID restaurantA;
    private UUID restaurantB;

    private UUID branchA;
    private UUID emptyBranchA;
    private UUID branchB;

    @BeforeEach
    void setUp() {
        restaurantA = UUID.randomUUID();
        restaurantB = UUID.randomUUID();

        branchA = UUID.randomUUID();
        emptyBranchA = UUID.randomUUID();
        branchB = UUID.randomUUID();

        UUID tableA = UUID.randomUUID();
        UUID tableB = UUID.randomUUID();

        insertRestaurant(restaurantA, "analytics-a");
        insertRestaurant(restaurantB, "analytics-b");

        insertBranch(branchA, restaurantA, "Restaurant A - Branch");
        insertBranch(emptyBranchA, restaurantA, "Restaurant A - Empty Branch");
        insertBranch(branchB, restaurantB, "Restaurant B - Branch");

        insertTable(tableA, restaurantA, branchA, "A-1");
        insertTable(tableB, restaurantB, branchB, "B-1");

        // Valid feedback belonging to Restaurant A.
        insertFeedback(UUID.randomUUID(), restaurantA, branchA, tableA);

        // Valid feedback belonging to Restaurant B.
        insertFeedback(UUID.randomUUID(), restaurantB, branchB, tableB);
    }

    @Test
    void branchComparisonReturnsOnlyTenantBranchesAndKeepsEmptyBranches() {
        AnalyticsFilter filter = new AnalyticsFilter(
                restaurantA,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );

        List<BranchStat> results = analyticsRepository.branches(filter);

        Map<UUID, BranchStat> byBranchId = results.stream()
                .collect(Collectors.toMap(
                        BranchStat::branchId,
                        Function.identity()
                ));

        assertEquals(2, results.size(),
                "Only branches belonging to Restaurant A should be returned");

        assertFalse(byBranchId.containsKey(branchB),
                "Restaurant B's branch must not appear in Restaurant A's results");

        BranchStat populatedBranch = byBranchId.get(branchA);

        assertNotNull(populatedBranch);
        assertEquals(1L, populatedBranch.count());
        assertEquals(5.0, populatedBranch.averageRating());

        BranchStat emptyBranch = byBranchId.get(emptyBranchA);

        assertNotNull(emptyBranch,
                "LEFT JOIN must preserve branches without feedback");
        assertEquals(0L, emptyBranch.count());
        assertNull(emptyBranch.averageRating());
    }

    private void insertRestaurant(UUID id, String slug) {
        jdbc.update("""
                INSERT INTO restaurants (id, name, slug, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """, id, "Analytics Integration Test", slug + "-" + id);
    }

    private void insertBranch(UUID id, UUID restaurantId, String name) {
        jdbc.update("""
                INSERT INTO branches (id, restaurant_id, name, is_active)
                VALUES (?, ?, ?, TRUE)
                """, id, restaurantId, name);
    }

    private void insertTable(UUID id, UUID restaurantId, UUID branchId, String label) {
        jdbc.update("""
                INSERT INTO tables
                    (id, restaurant_id, branch_id, label, qr_token, is_active)
                VALUES (?, ?, ?, ?, ?, TRUE)
                """, id, restaurantId, branchId, label,
                UUID.randomUUID().toString().replace("-", ""));
    }

    private void insertFeedback(UUID id, UUID restaurantId, UUID branchId, UUID tableId) {
        jdbc.update("""
                INSERT INTO feedbacks
                    (id, restaurant_id, branch_id, table_id, rating,
                     is_anonymous, language)
                VALUES (?, ?, ?, ?, 5, FALSE, 'en')
                """, id, restaurantId, branchId, tableId);
    }
}
