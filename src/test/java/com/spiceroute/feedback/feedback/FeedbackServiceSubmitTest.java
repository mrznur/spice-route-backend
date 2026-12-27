
package com.spiceroute.feedback.feedback;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.common.SlidingWindowRateLimiter;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Feedback;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.DiningSession;
import com.spiceroute.feedback.domain.DiningSessionStatus;
import com.spiceroute.feedback.domain.DiningOrder;
import com.spiceroute.feedback.domain.OrderStatus;
import com.spiceroute.feedback.domain.DiningBill;
import com.spiceroute.feedback.domain.BillStatus;
import com.spiceroute.feedback.dining.DiningBillRepository;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import com.spiceroute.feedback.dining.DiningOrderRepository;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.feedback.FeedbackRepository;
import com.spiceroute.feedback.manager.ManagerBranchRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FeedbackServiceSubmitTest {

    private FeedbackRepository feedbacks;
    private DiningTableRepository tables;
    private BranchRepository branches;
    private RestaurantRepository restaurants;
        private SlidingWindowRateLimiter limiter;
    private DiningSessionRepository sessions;
    private DiningOrderRepository orders;
    private DiningBillRepository bills;
    private DiningSession session;
    private FeedbackSubmissionService service;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();

    private DiningTable table;
    private Branch branch;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        feedbacks = mock(FeedbackRepository.class);
        tables = mock(DiningTableRepository.class);
        branches = mock(BranchRepository.class);
        restaurants = mock(RestaurantRepository.class);
        limiter = mock(SlidingWindowRateLimiter.class);
        sessions = mock(DiningSessionRepository.class);
        orders = mock(DiningOrderRepository.class);
        bills = mock(DiningBillRepository.class);

        when(limiter.tryAcquire(anyString(), anyInt(), any(Duration.class)))
                .thenReturn(true);

        service = new FeedbackSubmissionService(
                feedbacks, tables, branches, restaurants, limiter, sessions, orders, bills, 5, 60
        );

        table = new DiningTable();
        ReflectionTestUtils.setField(table, "id", tableId);
        table.setRestaurantId(restaurantId);
        table.setBranchId(branchId);
        table.setLabel("Table 1");
        table.setQrToken("token-123");
        table.setActive(true);

        branch = new Branch();
        ReflectionTestUtils.setField(branch, "id", branchId);
        branch.setRestaurantId(restaurantId);
        branch.setName("Main Branch");
        branch.setActive(true);

        restaurant = new Restaurant();
        restaurant.setStatus(RestaurantStatus.ACTIVE);

        when(tables.findByQrToken("token-123")).thenReturn(Optional.of(table));
        when(branches.findById(branchId)).thenReturn(Optional.of(branch));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        session = mock(DiningSession.class);
        when(session.getId()).thenReturn(UUID.randomUUID());
        when(session.getRestaurantId()).thenReturn(restaurantId);
        when(session.getBranchId()).thenReturn(branchId);
        when(session.getTableId()).thenReturn(tableId);
        when(session.getPublicToken()).thenReturn("token-123");
        when(session.getStatus()).thenReturn(DiningSessionStatus.OPEN);
        when(sessions.findOpenByPublicTokenForUpdate("token-123", "OPEN"))
                .thenReturn(Optional.of(session));
        when(feedbacks.existsByDiningSessionId(session.getId())).thenReturn(false);
        DiningOrder completedOrder = new DiningOrder();
        completedOrder.setDiningSessionId(session.getId());
        completedOrder.setStatus(OrderStatus.COMPLETED);
        when(orders.findAllByDiningSessionIdOrderByCreatedAtAsc(session.getId()))
                .thenReturn(java.util.List.of(completedOrder));
        DiningBill paidBill = new DiningBill();
        paidBill.setId(UUID.randomUUID());
        paidBill.setDiningSessionId(session.getId());
        paidBill.setStatus(BillStatus.PAID);
        when(bills.findByDiningSessionId(session.getId())).thenReturn(Optional.of(paidBill));

        when(feedbacks.save(any(Feedback.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void submitsFeedbackAndKeepsCustomerDetailsOutOfPublicResponse() {
        var request = new SubmitFeedbackRequest(
                " token-123 ", 5, "Khub bhalo, khabar shundor",
                "  Customer Name  ", " 01712345678 ", "en", false
        );

        var response = service.submit(request);

        verify(tables).findByQrToken("token-123");

        var captor = org.mockito.ArgumentCaptor.forClass(Feedback.class);
        verify(feedbacks).save(captor.capture());
        Feedback saved = captor.getValue();

        assertThat(saved.getRestaurantId()).isEqualTo(restaurantId);
        assertThat(saved.getBranchId()).isEqualTo(branchId);
        assertThat(saved.getTableId()).isEqualTo(tableId);
        assertThat(saved.getRating()).isEqualTo((short) 5);
        assertThat(saved.getComment()).isEqualTo("Khub bhalo, khabar shundor");
        assertThat(saved.getCustomerName()).isEqualTo("Customer Name");
        assertThat(saved.getCustomerPhone()).isEqualTo("01712345678");
        assertThat(saved.isAnonymous()).isFalse();
        assertThat(saved.getLanguage()).isEqualTo("banglish");

        assertThat(response.tableLabel()).isNull();
        assertThat(response.customerName()).isNull();
        assertThat(response.customerPhone()).isNull();
        assertThat(response.anonymous()).isFalse();
    }

    @Test
    void explicitAnonymousSubmissionDoesNotPersistCustomerDetails() {
        service.submit(new SubmitFeedbackRequest(
                "token-123", 4, "Good food",
                "Customer Name", "01712345678", "en", true
        ));

        var captor = org.mockito.ArgumentCaptor.forClass(Feedback.class);
        verify(feedbacks).save(captor.capture());
        Feedback saved = captor.getValue();

        assertThat(saved.isAnonymous()).isTrue();
        assertThat(saved.getCustomerName()).isNull();
        assertThat(saved.getCustomerPhone()).isNull();
    }

    @Test
    void submissionWithoutCustomerDetailsIsAutomaticallyAnonymous() {
        var response = service.submit(new SubmitFeedbackRequest(
                "token-123", 4, "Good food", " ", null, "bn", false
        ));

        var captor = org.mockito.ArgumentCaptor.forClass(Feedback.class);
        verify(feedbacks).save(captor.capture());
        Feedback saved = captor.getValue();

        assertThat(saved.isAnonymous()).isTrue();
        assertThat(saved.getCustomerName()).isNull();
        assertThat(saved.getCustomerPhone()).isNull();
        assertThat(saved.getLanguage()).isEqualTo("en");
        assertThat(response.anonymous()).isTrue();
    }

    @Test
    void detectsBanglaScriptInComment() {
        service.submit(new SubmitFeedbackRequest(
                "token-123", 5, "খাবার অনেক ভালো",
                null, null, "en", true
        ));

        var captor = org.mockito.ArgumentCaptor.forClass(Feedback.class);
        verify(feedbacks).save(captor.capture());
        assertThat(captor.getValue().getLanguage()).isEqualTo("bn");
    }

    @Test
    void usesAllowedLanguageHintWhenCommentIsBlank() {
        service.submit(new SubmitFeedbackRequest(
                "token-123", 5, "  ", null, null, "banglish", true
        ));

        var captor = org.mockito.ArgumentCaptor.forClass(Feedback.class);
        verify(feedbacks).save(captor.capture());

        assertThat(captor.getValue().getComment()).isNull();
        assertThat(captor.getValue().getLanguage()).isEqualTo("banglish");
    }

    @Test
    void defaultsToEnglishForUnsupportedLanguageHint() {
        service.submit(new SubmitFeedbackRequest(
                "token-123", 5, null, null, null, "fr", true
        ));

        var captor = org.mockito.ArgumentCaptor.forClass(Feedback.class);
        verify(feedbacks).save(captor.capture());
        assertThat(captor.getValue().getLanguage()).isEqualTo("en");
    }

    @Test
    void unknownQrTokenReturnsNotFound() {
        when(tables.findByQrToken("unknown")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.submit(request("unknown")))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException exception = (ApiException) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(exception.getMessage()).isEqualTo("QR code not found");
                });

        verify(feedbacks, never()).save(any());
    }

    @Test
    void inactiveTableReturnsGone() {
        table.setActive(false);

        assertThatThrownBy(() -> service.submit(request("token-123")))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException exception = (ApiException) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.GONE);
                    assertThat(exception.getMessage())
                            .isEqualTo("This table is no longer active");
                });

        verify(feedbacks, never()).save(any());
    }

    @Test
    void inactiveBranchReturnsGone() {
        branch.setActive(false);
        assertInactiveQrReturnsGone();
    }

    @Test
    void missingBranchReturnsGone() {
        when(branches.findById(branchId)).thenReturn(Optional.empty());
        assertInactiveQrReturnsGone();
    }

    @Test
    void tableAndBranchFromDifferentRestaurantsRejectSubmission() {
        branch.setRestaurantId(UUID.randomUUID());

        assertThatThrownBy(() -> service.submit(request("token-123")))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException exception = (ApiException) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.GONE);
                    assertThat(exception.getMessage())
                            .isEqualTo("This QR code is no longer active");
                });

        verify(restaurants, never()).findById(any());
        verify(feedbacks, never()).save(any());
    }

    @Test
    void suspendedRestaurantReturnsGone() {
        restaurant.setStatus(RestaurantStatus.SUSPENDED);
        assertInactiveQrReturnsGone();
    }

    @Test
    void ipRateLimitRejectsSubmissionBeforeLookingUpQrToken() {
        when(limiter.tryAcquire(eq("ip:unknown"), eq(60), any(Duration.class)))
                .thenReturn(false);

        assertTooManyRequests();
        verify(tables, never()).findByQrToken(anyString());
        verify(feedbacks, never()).save(any());
    }

    @Test
    void tableRateLimitRejectsSubmissionBeforeLookingUpQrToken() {
        when(limiter.tryAcquire(eq("ip:unknown"), eq(60), any(Duration.class)))
                .thenReturn(true);
        when(limiter.tryAcquire(
                eq("table:unknown:token-123"), eq(5), any(Duration.class)
        )).thenReturn(false);

        assertTooManyRequests();
        verify(tables, never()).findByQrToken(anyString());
        verify(feedbacks, never()).save(any());
    }

    private void assertInactiveQrReturnsGone() {
        assertThatThrownBy(() -> service.submit(request("token-123")))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException exception = (ApiException) error;
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.GONE);
                    assertThat(exception.getMessage())
                            .isEqualTo("This QR code is no longer active");
                });

        verify(feedbacks, never()).save(any());
    }

    private void assertTooManyRequests() {
        assertThatThrownBy(() -> service.submit(request("token-123")))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> {
                    ApiException exception = (ApiException) error;
                    assertThat(exception.getStatus())
                            .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(exception.getMessage()).isEqualTo(
                            "Too many submissions. Please try again in a few minutes."
                    );
                });
    }

    private SubmitFeedbackRequest request(String token) {
        return new SubmitFeedbackRequest(
                token, 5, "Good food", null, null, "en", true
        );
    }
}
