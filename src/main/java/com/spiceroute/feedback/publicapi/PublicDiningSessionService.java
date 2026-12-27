package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningSession;
import com.spiceroute.feedback.domain.DiningSessionStatus;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

@Service
public class PublicDiningSessionService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final DiningTableRepository tables;
    private final BranchRepository branches;
    private final RestaurantRepository restaurants;
    private final DiningSessionRepository sessions;

    public PublicDiningSessionService(
            DiningTableRepository tables,
            BranchRepository branches,
            RestaurantRepository restaurants,
            DiningSessionRepository sessions
    ) {
        this.tables = tables;
        this.branches = branches;
        this.restaurants = restaurants;
        this.sessions = sessions;
    }

    /**
     * Opens a dining session for an eligible QR table, or returns the existing
     * open session. The database partial unique index serializes concurrent scans.
     */
    @Transactional
    public PublicDiningSessionResponse openOrReuse(String qrToken) {
        DiningTable table = tables.findByQrToken(qrToken)
                .filter(DiningTable::isActive)
                .orElseThrow(PublicDiningSessionService::notFound);

        Branch branch = branches.findById(table.getBranchId())
                .filter(Branch::isActive)
                .orElseThrow(PublicDiningSessionService::notFound);

        // Verify the branch belongs to the same tenant as the QR table.
        if (!branch.getRestaurantId().equals(table.getRestaurantId())) {
            throw notFound();
        }

        Restaurant restaurant = restaurants.findById(table.getRestaurantId())
                .filter(value -> value.getStatus() == RestaurantStatus.ACTIVE)
                .orElseThrow(PublicDiningSessionService::notFound);

        sessions.insertOpenIfAbsent(
                UUID.randomUUID(),
                table.getRestaurantId(),
                table.getBranchId(),
                table.getId(),
                newPublicToken()
        );

        DiningSession session = sessions
                .findFirstByTableIdAndStatusOrderByOpenedAtDesc(
                        table.getId(), DiningSessionStatus.OPEN)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.CONFLICT,
                        "Could not open a dining session. Please scan again."
                ));

        return PublicDiningSessionResponse.from(
                session, restaurant.getName(), branch.getName(), table.getLabel()
        );
    }

    private static String newPublicToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "QR code not found or inactive");
    }
}
