package com.spiceroute.feedback.feedback;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Feedback;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.manager.ManagerBranchRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class FeedbackService {

    private static final Set<String> ALLOWED_LANGUAGES =
            Set.of("en", "bn", "banglish");

    private final FeedbackRepository feedbacks;
    private final DiningTableRepository tables;
    private final BranchRepository branches;
    private final ManagerBranchRepository managerBranches;

    public FeedbackService(
            FeedbackRepository feedbacks,
            DiningTableRepository tables,
            BranchRepository branches,
            ManagerBranchRepository managerBranches
    ) {
        this.feedbacks = feedbacks;
        this.tables = tables;
        this.branches = branches;
        this.managerBranches = managerBranches;
    }

    @Transactional(readOnly = true)
    public FeedbackPageResponse list(UUID branchId, UUID tableId, Short minRating,
            Short maxRating, String language, Instant from, Instant to, int page, int size) {
        return list(branchId, tableId, minRating, maxRating, language, from, to, page, size, null);
    }

    /**
     * Paginated feedback list.
     *
     * SUPER_ADMIN sees all restaurants.
     * OWNER sees all branches in their restaurant.
     * MANAGER sees only assigned branches.
     */
    @Transactional(readOnly = true)
    public FeedbackPageResponse list(
            UUID branchId,
            UUID tableId,
            Short minRating,
            Short maxRating,
            String language,
            Instant from,
            Instant to,
            int page,
            int size,
            String search
    ) {
        AuthPrincipal principal = CurrentUser.get();
        Role role = principal.role();

        UUID restaurantId = role == Role.SUPER_ADMIN
                ? null
                : CurrentUser.restaurantId();

        Set<UUID> allowedBranchIds = getAllowedBranchIds(principal);

        validateBranchFilter(branchId, allowedBranchIds, role, restaurantId);

        if (language != null && !ALLOWED_LANGUAGES.contains(language)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported feedback language"
            );
        }

        validateTableFilter(
                tableId, branchId, allowedBranchIds, role, restaurantId
        );

        int safePage = Math.max(page, 0);
        int safeSize = Math.max(1, Math.min(size, 100));

        PageRequest pageRequest = PageRequest.of(
                safePage,
                safeSize,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );

        var spec = role == Role.SUPER_ADMIN
                ? FeedbackSpecs.searchPlatformWide(
                        branchId, tableId, minRating, maxRating,
                        language, from, to
                )
                : FeedbackSpecs.search(
                        restaurantId, allowedBranchIds, branchId, tableId,
                        minRating, maxRating, language, from, to
                );

        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("comment")), pattern),
                    cb.like(cb.lower(root.get("customerName")), pattern),
                    cb.like(cb.lower(root.get("customerPhone")), pattern),
                    cb.like(cb.lower(root.get("foodComment")), pattern),
                    cb.like(cb.lower(root.get("serviceComment")), pattern),
                    cb.like(cb.lower(root.get("ambienceComment")), pattern)
            ));
        }
        Page<Feedback> result = feedbacks.findAll(spec, pageRequest);

        // Load labels in one query for the current page.
        List<UUID> tableIds = result.getContent()
                .stream()
                .map(Feedback::getTableId)
                .distinct()
                .toList();

        var tableLabels = tables.findAllById(tableIds)
                .stream()
                .collect(Collectors.toMap(
                        DiningTable::getId,
                        DiningTable::getLabel
                ));

        List<FeedbackResponse> content = result.getContent()
                .stream()
                .map(feedback -> FeedbackResponse.forDashboard(
                        feedback,
                        tableLabels.get(feedback.getTableId())
                ))
                .toList();

        return new FeedbackPageResponse(
                content,
                result.getTotalElements(),
                result.getTotalPages(),
                safePage,
                safeSize
        );
    }

    /**
     * Dashboard feedback statistics.
     * Uses the same authorization scope as list().
     */
    @Transactional(readOnly = true)
    public FeedbackStatsResponse stats(UUID branchId) {
        AuthPrincipal principal = CurrentUser.get();
        Role role = principal.role();

        UUID restaurantId = role == Role.SUPER_ADMIN
                ? null
                : CurrentUser.restaurantId();

        Set<UUID> allowedBranchIds = getAllowedBranchIds(principal);

        validateBranchFilter(branchId, allowedBranchIds, role, restaurantId);

        long five = countByRating(
                restaurantId, allowedBranchIds, branchId, role, (short) 5
        );
        long four = countByRating(
                restaurantId, allowedBranchIds, branchId, role, (short) 4
        );
        long three = countByRating(
                restaurantId, allowedBranchIds, branchId, role, (short) 3
        );
        long two = countByRating(
                restaurantId, allowedBranchIds, branchId, role, (short) 2
        );
        long one = countByRating(
                restaurantId, allowedBranchIds, branchId, role, (short) 1
        );

        long total = five + four + three + two + one;

        Double avg = total == 0
                ? null
                : (5.0 * five
                    + 4.0 * four
                    + 3.0 * three
                    + 2.0 * two
                    + one) / total;

        return new FeedbackStatsResponse(
                total, avg, five, four, three, two, one
        );
    }

    private long countByRating(
            UUID restaurantId,
            Set<UUID> allowedBranchIds,
            UUID branchId,
            Role role,
            short rating
    ) {
        var spec = role == Role.SUPER_ADMIN
                ? FeedbackSpecs.searchPlatformWide(
                        branchId, null, rating, rating, null, null, null
                )
                : FeedbackSpecs.search(
                        restaurantId, allowedBranchIds, branchId, null,
                        rating, rating, null, null, null
                );

        return feedbacks.count(spec);
    }

    /**
     * OWNER: null means all branches in their restaurant.
     * MANAGER: assigned branch IDs only.
     * SUPER_ADMIN: null means platform-wide.
     */
    private Set<UUID> getAllowedBranchIds(AuthPrincipal principal) {
        if (principal.role() == Role.SUPER_ADMIN
                || principal.role() == Role.OWNER) {
            return null;
        }

        if (principal.role() == Role.MANAGER) {
            return managerBranches.findByUserId(principal.userId())
                    .stream()
                    .map(managerBranch -> managerBranch.getBranchId())
                    .collect(Collectors.toSet());
        }

        throw new ApiException(
                HttpStatus.FORBIDDEN,
                "This account cannot access feedback"
        );
    }

    private void validateBranchFilter(
            UUID branchId,
            Set<UUID> allowedBranchIds,
            Role role,
            UUID restaurantId
    ) {
        if (branchId == null) {
            return;
        }

        if (role == Role.SUPER_ADMIN) {
            return;
        }

        boolean branchAccessible = branches.findById(branchId)
                .map(branch -> {
                    if (!branch.getRestaurantId().equals(restaurantId)) {
                        return false;
                    }

                    return allowedBranchIds == null
                            || allowedBranchIds.contains(branchId);
                })
                .orElse(false);

        if (!branchAccessible) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "Branch not found"
            );
        }
    }

    private void validateTableFilter(
            UUID tableId,
            UUID branchId,
            Set<UUID> allowedBranchIds,
            Role role,
            UUID restaurantId
    ) {
        if (tableId == null) {
            return;
        }

        DiningTable table = tables.findById(tableId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Table not found"
                ));

        boolean sameRestaurant = role == Role.SUPER_ADMIN
                || table.getRestaurantId().equals(restaurantId);

        boolean allowedBranch = allowedBranchIds == null
                || allowedBranchIds.contains(table.getBranchId());

        boolean sameRequestedBranch = branchId == null
                || branchId.equals(table.getBranchId());

        if (!sameRestaurant || !allowedBranch || !sameRequestedBranch) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "Table not found"
            );
        }
    }
}
