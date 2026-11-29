
package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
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
import com.spiceroute.feedback.repository.AiUsageLogRepository;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.FeedbackRepository;
import com.spiceroute.feedback.security.AuthPrincipal;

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
    private AiUsageLogRepository usageLogs;

    @MockitoBean
    private AiUsageLogService usageLogService;

    @MockitoBean
    private BranchService branchService;

    @MockitoBean
    private BranchRepository branches;

    @MockitoBean
    private GeminiClient gemini;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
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

        when(usageLogs
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        eq(restaurantId),
                        any(Instant.class),
                        any(Instant.class)
                ))
                .thenReturn(2L);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> aiSummaryService.summarise(request(branchId))
        );

        assertEquals(
                HttpStatus.TOO_MANY_REQUESTS,
                exception.getStatus()
        );

        verify(gemini, never()).generate(anyString());
    }

    @Test
    void allowsRequestWhenUsageIsBelowDailyLimit() {
        UUID restaurantId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        authenticateOwner(userId, restaurantId);
        mockBranch(restaurantId, branchId);
        mockFeedback();
        mockCacheMiss(restaurantId, branchId);

        when(usageLogs
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        eq(restaurantId),
                        any(Instant.class),
                        any(Instant.class)
                ))
                .thenReturn(1L);

        String validGeminiJson = """
                {
                  "overallSentiment": "positive",
                  "praises": [],
                  "complaints": [],
                  "recurringIssues": [],
                  "suggestions": []
                }
                """;

        when(gemini.generate(anyString()))
                .thenReturn(new GeminiClient.GeminiResult(
                        validGeminiJson,
                        100,
                        50
                ));

        AiSummaryResponse response =
                aiSummaryService.summarise(request(branchId));

        assertFalse(response.cached());

        verify(gemini).generate(anyString());
    }

    @Test
    void returnsCachedSummaryEvenWhenDailyLimitHasBeenReached() {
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
                      "mentionCount": 1,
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

        // A cache hit must bypass quota counting and Gemini entirely.
        verify(usageLogs, never())
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        eq(restaurantId),
                        any(Instant.class),
                        any(Instant.class)
                );

        verify(usageLogService, never()).lockRestaurant(restaurantId);
        verify(gemini, never()).generate(anyString());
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
}
