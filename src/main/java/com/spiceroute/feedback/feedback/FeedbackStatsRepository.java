package com.spiceroute.feedback.feedback;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Set;
import java.util.UUID;

/**
 * PostgreSQL aggregation for the feedback dashboard.
 * Optional filters are appended only when present, avoiding untyped nullable
 * UUID parameters in predicates such as ":branchId IS NULL OR ...".
 */
@Repository
public class FeedbackStatsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public FeedbackStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public FeedbackStatsResponse aggregate(
            UUID restaurantId,
            boolean platformWide,
            UUID branchId,
            Set<UUID> allowedBranchIds
    ) {
        if (allowedBranchIds != null && allowedBranchIds.isEmpty()) {
            return emptyStats();
        }

        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*) AS total_feedback,
                       AVG(f.rating)::float8 AS average_rating,
                       COUNT(*) FILTER (WHERE f.rating = 5) AS five_star,
                       COUNT(*) FILTER (WHERE f.rating = 4) AS four_star,
                       COUNT(*) FILTER (WHERE f.rating = 3) AS three_star,
                       COUNT(*) FILTER (WHERE f.rating = 2) AS two_star,
                       COUNT(*) FILTER (WHERE f.rating = 1) AS one_star
                FROM feedbacks f
                WHERE 1 = 1
                """);
        MapSqlParameterSource params = new MapSqlParameterSource();

        if (!platformWide) {
            sql.append(" AND f.restaurant_id = :restaurantId");
            params.addValue("restaurantId", restaurantId);
        }
        if (branchId != null) {
            sql.append(" AND f.branch_id = :branchId");
            params.addValue("branchId", branchId);
        }
        if (allowedBranchIds != null) {
            sql.append(" AND f.branch_id IN (:allowedBranchIds)");
            params.addValue("allowedBranchIds", allowedBranchIds);
        }

        return jdbc.queryForObject(sql.toString(), params, (rs, rowNum) ->
                new FeedbackStatsResponse(
                        rs.getLong("total_feedback"),
                        rs.getObject("average_rating", Double.class),
                        rs.getLong("five_star"),
                        rs.getLong("four_star"),
                        rs.getLong("three_star"),
                        rs.getLong("two_star"),
                        rs.getLong("one_star")
                ));
    }

    private static FeedbackStatsResponse emptyStats() {
        return new FeedbackStatsResponse(0, null, 0, 0, 0, 0, 0);
    }
}
