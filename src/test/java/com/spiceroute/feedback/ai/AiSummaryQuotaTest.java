
package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.AiSummary;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.Feedback;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.repository.AiSummaryRepository;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.FeedbackRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.subscription.SubscriptionLimitService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest(properties = "app.ai.daily-limit=2")
@ActiveProfiles("test")
class AiSummaryQuotaTest {

    @Autowired
    private AiSummaryService aiSummaryService;

    @MockitoBean
    private FeedbackRepository feedbacks;

    @MockitoBean
    private AiSummaryRepository summaries;

    @MockitoBean
    private AiSummaryTransactionService transactionService;

    @MockitoBean
    private BranchService branchService;

    @MockitoBean
    private BranchRepository branches;

    @MockitoBean
    private AiProvider aiProvider;

    @MockitoBean
    private SubscriptionLimitService subscriptionLimits;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsRequestWhenSubscriptionDoesNotIncludeAiSummaries() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);

        doThrow(new ApiException(
        HttpStatus.CONFLICT,
        "AI summaries are not included in your Starter plan."
        )).when(subscriptionLimits).requireAiSummaries(restaurantId);
        ApiException exception = assertThrows(
                ApiException.class,
                () -> aiSummaryService.summarise(request(branchId))
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());

        verify(subscriptionLimits).requireAiSummaries(restaurantId);
        verify(feedbacks, never()).findAll(
                org.mockito.ArgumentMatchers
                        .<org.springframework.data.jpa.domain.Specification<Feedback>>any()
        );
        verify(summaries, never())
                .findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
                        any(UUID.class),
                        any(UUID.class),
                        any(LocalDate.class),
                        any(LocalDate.class),
                        anyString()
                );
        verify(transactionService, never()).reserveQuota(
                any(UUID.class),
                any(UUID.class),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString()
        );
        verify(aiProvider, never()).generate(anyString());
    }

    @Test
    void rejectsRequestWhenDailyLimitHasBeenReached() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);
        mockFeedback();
        mockCacheMiss(restaurantId, branchId);

        when(transactionService.reserveQuota(
                eq(restaurantId),
                eq(branchId),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString(),
                eq(false)
        )).thenThrow(new ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "Daily AI summary limit reached"
        ));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> aiSummaryService.summarise(request(branchId))
        );

        assertEquals(
                HttpStatus.TOO_MANY_REQUESTS,
                exception.getStatus()
        );

        verify(aiProvider, never()).generate(anyString());
    }

    @Test
    void allowsRequestWhenUsageIsBelowDailyLimit() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);
        mockFeedback();
        mockCacheMiss(restaurantId, branchId);

        when(transactionService.reserveQuota(
                eq(restaurantId),
                eq(branchId),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString(),
                eq(false)
        )).thenReturn(new AiSummaryTransactionService.ReservationResult(
                null,
                reservationId
        ));

        String validGeminiJson = """
                {
                  "overallSentiment": "positive",
                  "praises": [],
                  "complaints": [],
                  "recurringIssues": [],
                  "suggestions": []
                }
                """;

        when(aiProvider.generate(anyString()))
                .thenAnswer(invocation -> {
                    assertFalse(
                            TransactionSynchronizationManager
                                    .isActualTransactionActive(),
                            "AI provider must run outside a database transaction"
                    );

                    return new AiGenerationResult(
                            validGeminiJson,
                            100,
                            50
                    );
                });

        AiSummary savedSummary = mockSavedSummary(branchId);

        when(transactionService.completeReservation(
                eq(reservationId),
                any(AiSummary.class),
                eq(100),
                eq(50)
        )).thenReturn(savedSummary);

        AiSummaryResponse response =
                aiSummaryService.summarise(request(branchId));

        assertFalse(response.cached());

        verify(subscriptionLimits).requireAiSummaries(restaurantId);

        verify(transactionService).reserveQuota(
                eq(restaurantId),
                eq(branchId),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString(),
                eq(false)
        );

        verify(aiProvider).generate(anyString());

        verify(transactionService).completeReservation(
                eq(reservationId),
                any(AiSummary.class),
                eq(100),
                eq(50)
        );
    }

    @Test
    void stripsPiiFromGeneratedFindingsIssuesAndSuggestions() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);
        mockFeedback();
        mockCacheMiss(restaurantId, branchId);

        when(transactionService.reserveQuota(
                eq(restaurantId),
                eq(branchId),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString(),
                eq(false)
        )).thenReturn(new AiSummaryTransactionService.ReservationResult(
                null,
                reservationId
        ));

        String geminiJson = """
                {
                  "overallSentiment": "positive",
                  "praises": [
                    {
                      "finding": "My name is John Doe; call 01712345678",
                      "supportingCommentIds": [],
                      "examples": []
                    }
                  ],
                  "complaints": [],
                  "recurringIssues": [
                    "Contact customer@example.com about the complaint"
                  ],
                  "suggestions": [
                    "Call me at +1 212 555 0199"
                  ]
                }
                """;

        when(aiProvider.generate(anyString())).thenReturn(
                new AiGenerationResult(geminiJson, 100, 50)
        );

        AiSummary savedSummary = mockSavedSummary(branchId);

        when(transactionService.completeReservation(
                eq(reservationId),
                any(AiSummary.class),
                eq(100),
                eq(50)
        )).thenAnswer(invocation -> {
            AiSummary submitted = invocation.getArgument(1);
            when(savedSummary.getResult()).thenReturn(submitted.getResult());
            return savedSummary;
        });

        AiSummaryResponse response =
                aiSummaryService.summarise(request(branchId));

        assertEquals(
                "[name]; call [phone]",
                response.praises().get(0).finding()
        );

        assertEquals(
                "Contact [email] about the complaint",
                response.recurringIssues().get(0)
        );

        assertEquals(
                "Call me at [phone]",
                response.suggestions().get(0)
        );

        String savedJson = savedSummary.getResult();

        assertFalse(savedJson.contains("John Doe"));
        assertFalse(savedJson.contains("01712345678"));
        assertFalse(savedJson.contains("customer@example.com"));
        assertFalse(savedJson.contains("+1 212 555 0199"));
    }

    @Test
    void returnsCachedSummaryWithoutReservingQuota() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);
        mockFeedback();

        LocalDate date = LocalDate.of(2026, 11, 28);

        AiSummary cachedSummary = org.mockito.Mockito.mock(AiSummary.class);

        when(cachedSummary.getId()).thenReturn(UUID.randomUUID());
        when(cachedSummary.getBranchId()).thenReturn(branchId);
        when(cachedSummary.getDateFrom()).thenReturn(date);
        when(cachedSummary.getDateTo()).thenReturn(date);
        when(cachedSummary.getCommentCount()).thenReturn(5);
        when(cachedSummary.getCreatedAt())
                .thenReturn(Instant.parse("2026-11-28T10:00:00Z"));

        when(cachedSummary.getResult()).thenReturn("""
                {
                  "overallSentiment": "positive",
                  "praises": [
                    {
                      "finding": "Great food",
                      "examples": ["The food was excellent."]
                    }
                  ],
                  "complaints": [],
                  "recurringIssues": [],
                  "suggestions": []
                }
                """);

        when(summaries
                .findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
                        eq(restaurantId),
                        eq(branchId),
                        any(LocalDate.class),
                        any(LocalDate.class),
                        anyString()
                ))
                .thenReturn(Optional.of(cachedSummary));

        AiSummaryResponse response =
                aiSummaryService.summarise(request(branchId));

        assertTrue(response.cached());
        assertEquals("positive", response.overallSentiment());
        assertEquals(1, response.praises().size());
        assertEquals("Great food", response.praises().get(0).finding());
        assertEquals(0, response.praises().get(0).mentionCount());

        verify(transactionService, never()).reserveQuota(
                any(UUID.class),
                any(UUID.class),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString()
        );

        verify(aiProvider, never()).generate(anyString());
    }

    @Test
    void marksReservationFailedWhenGeminiThrowsException() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);
        mockFeedback();
        mockCacheMiss(restaurantId, branchId);

        when(transactionService.reserveQuota(
                eq(restaurantId),
                eq(branchId),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString(),
                eq(false)
        )).thenReturn(new AiSummaryTransactionService.ReservationResult(
                null,
                reservationId
        ));

        when(aiProvider.generate(anyString()))
                .thenThrow(new RuntimeException("AI provider unavailable"));

        assertThrows(
                RuntimeException.class,
                () -> aiSummaryService.summarise(request(branchId))
        );

        verify(transactionService).failReservation(reservationId, restaurantId);
    }

    private void authenticateOwner(UUID userId, UUID restaurantId) {
        AuthPrincipal principal = new AuthPrincipal(
                userId,
                "owner@test.com",
                Role.OWNER,
                restaurantId
        );

        var authentication = new UsernamePasswordAuthenticationToken(
                principal,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_OWNER"))
        );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }

    private void mockBranch(UUID restaurantId, UUID branchId) {
        Branch branch = org.mockito.Mockito.mock(Branch.class);

        when(branch.getRestaurantId()).thenReturn(restaurantId);
        when(branches.findById(branchId))
                .thenReturn(Optional.of(branch));
    }

    @Test
    void assignsStableEvidenceIdsWhenFeedbackRepositoryOrderChanges() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);
        mockCacheMiss(restaurantId, branchId);

        List<Feedback> firstOrder = List.of(
                feedback("The food was excellent."),
                feedback("Service was very friendly."),
                feedback("The restaurant was clean."),
                feedback("The food arrived quickly."),
                feedback("Prices were reasonable.")
        );

        List<Feedback> reversedOrder = List.of(
                firstOrder.get(4),
                firstOrder.get(3),
                firstOrder.get(2),
                firstOrder.get(1),
                firstOrder.get(0)
        );

        when(feedbacks.findAll(
                org.mockito.ArgumentMatchers
                        .<org.springframework.data.jpa.domain.Specification<Feedback>>any()
        )).thenReturn(firstOrder, reversedOrder);

        when(transactionService.reserveQuota(
                eq(restaurantId),
                eq(branchId),
                any(LocalDate.class),
                any(LocalDate.class),
                anyString(),
                eq(false)
        )).thenReturn(new AiSummaryTransactionService.ReservationResult(
                null,
                reservationId
        ));

        String validJson = """
                {
                  "overallSentiment": "positive",
                  "praises": [],
                  "complaints": [],
                  "recurringIssues": [],
                  "suggestions": []
                }
                """;

        String[] capturedPrompts = new String[2];
        int[] promptIndex = {0};

        when(aiProvider.generate(anyString())).thenAnswer(invocation -> {
            capturedPrompts[promptIndex[0]++] = invocation.getArgument(0);
            return new AiGenerationResult(validJson, 100, 50);
        });

        AiSummary savedSummary = mockSavedSummary(branchId);

        when(transactionService.completeReservation(
                eq(reservationId),
                any(AiSummary.class),
                eq(100),
                eq(50)
        )).thenReturn(savedSummary);

        aiSummaryService.summarise(request(branchId));
        aiSummaryService.summarise(request(branchId));

        assertEquals(2, promptIndex[0]);
        assertEquals(capturedPrompts[0], capturedPrompts[1]);

        String prompt = capturedPrompts[0];

        assertTrue(prompt.contains("[C1] [general] Prices were reasonable."));
        assertTrue(prompt.contains("[C2] [general] Service was very friendly."));
        assertTrue(prompt.contains("[C3] [general] The food arrived quickly."));
        assertTrue(prompt.contains("[C4] [general] The food was excellent."));
        assertTrue(prompt.contains("[C5] [general] The restaurant was clean."));
    }

    private void mockFeedback() {
        List<Feedback> comments = List.of(
                feedback("The food was excellent."),
                feedback("Service was very friendly."),
                feedback("The restaurant was clean."),
                feedback("The food arrived quickly."),
                feedback("Prices were reasonable.")
        );

        when(feedbacks.findAll(
                org.mockito.ArgumentMatchers
                        .<org.springframework.data.jpa.domain.Specification<Feedback>>any()
        )).thenReturn(comments);
    }

    private void mockCacheMiss(UUID restaurantId, UUID branchId) {
        when(summaries
                .findByRestaurantIdAndBranchIdAndDateFromAndDateToAndInputHash(
                        eq(restaurantId),
                        eq(branchId),
                        any(LocalDate.class),
                        any(LocalDate.class),
                        anyString()
                ))
                .thenReturn(Optional.empty());
    }

    private AiSummary mockSavedSummary(UUID branchId) {
        AiSummary summary = org.mockito.Mockito.mock(AiSummary.class);

        when(summary.getId()).thenReturn(UUID.randomUUID());
        when(summary.getBranchId()).thenReturn(branchId);
        when(summary.getDateFrom()).thenReturn(LocalDate.of(2026, 11, 28));
        when(summary.getDateTo()).thenReturn(LocalDate.of(2026, 11, 28));
        when(summary.getCommentCount()).thenReturn(5);
        when(summary.getCreatedAt())
                .thenReturn(Instant.parse("2026-11-28T10:00:00Z"));
        when(summary.getResult()).thenReturn("""
                {
                  "overallSentiment": "positive",
                  "praises": [],
                  "complaints": [],
                  "recurringIssues": [],
                  "suggestions": []
                }
                """);

        return summary;
    }

    private AiSummaryRequest request(UUID branchId) {
        return new AiSummaryRequest(
                branchId,
                LocalDate.of(2026, 11, 28),
                LocalDate.of(2026, 11, 28)
        );
    }

    private Feedback feedback(String comment) {
        Feedback feedback = new Feedback();
        feedback.setComment(comment);
        return feedback;
    }

    @Test
    void usesDhakaLocalDateBoundariesForFeedbackSelection() {
        LocalDate date = LocalDate.of(2026, 12, 5);

        AiSummaryService.DateBounds bounds = AiSummaryService.dateBounds(
                date,
                date,
                ZoneId.of("Asia/Dhaka")
        );

        assertEquals(
                Instant.parse("2026-12-04T18:00:00Z"),
                bounds.from()
        );

        assertEquals(
                Instant.parse("2026-12-05T18:00:00Z"),
                bounds.toExclusive()
        );
    }
}
