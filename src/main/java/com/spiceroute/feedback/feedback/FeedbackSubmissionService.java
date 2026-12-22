package com.spiceroute.feedback.feedback;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Feedback;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.feedback.FeedbackRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.time.Duration;
import java.util.Set;

@Service
public class FeedbackSubmissionService {
    private static final Set<String> ALLOWED_LANGUAGES = Set.of("en", "bn", "banglish");
    private static final Duration TABLE_WINDOW = Duration.ofMinutes(10);
    private static final Duration IP_WINDOW = Duration.ofHours(1);

    private final FeedbackRepository feedbacks;
    private final DiningTableRepository tables;
    private final BranchRepository branches;
    private final RestaurantRepository restaurants;
    private final SlidingWindowRateLimiter limiter;
    private final int perTableLimit;
    private final int perIpLimit;

    public FeedbackSubmissionService(
            FeedbackRepository feedbacks,
            DiningTableRepository tables,
            BranchRepository branches,
            RestaurantRepository restaurants,
            SlidingWindowRateLimiter limiter,
            @Value("${app.rate-limit.per-table:5}") int perTableLimit,
            @Value("${app.rate-limit.per-ip:60}") int perIpLimit
    ) {
        this.feedbacks = feedbacks;
        this.tables = tables;
        this.branches = branches;
        this.restaurants = restaurants;
        this.limiter = limiter;
        this.perTableLimit = perTableLimit;
        this.perIpLimit = perIpLimit;
    }

/**
     * Public endpoint — no authentication required.
     * QR token identifies the table.
     */
    @Transactional
    public FeedbackResponse submit(SubmitFeedbackRequest req) {
        String token = req.qrToken().trim();
        String ip = clientIp();

        if (!limiter.tryAcquire("ip:" + ip, perIpLimit, IP_WINDOW)
                || !limiter.tryAcquire(
                        "table:" + ip + ":" + token,
                        perTableLimit,
                        TABLE_WINDOW
                )) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many submissions. Please try again in a few minutes."
            );
        }

        DiningTable table = tables.findByQrToken(token)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "QR code not found"
                ));

        if (!table.isActive()) {
            throw new ApiException(
                    HttpStatus.GONE,
                    "This table is no longer active"
            );
        }

        Branch branch = branches.findById(table.getBranchId())
                .filter(Branch::isActive)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.GONE,
                        "This QR code is no longer active"
                ));

        // A table and its branch must belong to the same restaurant.
        // The database currently enforces these foreign keys independently.
        if (!branch.getRestaurantId().equals(table.getRestaurantId())) {
            throw new ApiException(
                    HttpStatus.GONE,
                    "This QR code is no longer active"
            );
        }

        restaurants.findById(branch.getRestaurantId())
                .filter(r -> r.getStatus() == RestaurantStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.GONE,
                        "This QR code is no longer active"
                ));

        String comment = blankToNull(req.comment());
        String name = blankToNull(req.customerName());
        String phone = blankToNull(req.customerPhone());

        boolean anonymous =
                Boolean.TRUE.equals(req.anonymous())
                        || (name == null && phone == null);

        if (anonymous) {
            name = null;
            phone = null;
        }

        String language;

        if (comment != null) {
            language = LanguageDetector.detect(comment);
        } else {
            language = req.language() != null
                    && ALLOWED_LANGUAGES.contains(req.language())
                    ? req.language()
                    : "en";
        }

        Feedback feedback = new Feedback();
        feedback.setRestaurantId(table.getRestaurantId());
        feedback.setBranchId(table.getBranchId());
        feedback.setTableId(table.getId());
        feedback.setRating(req.rating().shortValue());
        feedback.setComment(comment);
        feedback.setCustomerName(name);
        feedback.setCustomerPhone(phone);
        feedback.setAnonymous(anonymous);
        feedback.setLanguage(language);

        return FeedbackResponse.from(feedbacks.save(feedback));
    }

/**
     * Behind a reverse proxy, configure
     * server.forward-headers-strategy=framework.
     */
    private static String clientIp() {
        if (RequestContextHolder.getRequestAttributes()
                instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest().getRemoteAddr();
        }

        return "unknown";
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }

        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
