package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.spiceroute.feedback.domain.AiSummary;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AiSummaryResultMapperTest {
    private final AiSummaryResultMapper mapper = new AiSummaryResultMapper();

    @Test
    void derivesMentionCountsOnlyFromValidDistinctCommentIds() {
        String result = mapper.sanitizeResult("""
                {
                  "overallSentiment": "POSITIVE",
                  "executiveOverview": "Call 01712345678",
                  "praises": [{
                    "finding": "My name is John Doe",
                    "mentionCount": 99,
                    "supportingCommentIds": ["C1", "C2", "C2", "C99", "invalid"],
                    "examples": ["The food was excellent.", "Invented evidence"]
                  }],
                  "complaints": [],
                  "recurringIssues": ["Email customer@example.com"],
                  "suggestions": []
                }
                """, List.of("The food was excellent.", "Service was friendly."));

        assertTrue(result.contains("\\"overallSentiment\\":\\"positive\\""));
        assertFalse(result.contains("01712345678"));
        assertFalse(result.contains("John Doe"));
        assertFalse(result.contains("customer@example.com"));
        assertTrue(result.contains("\\"mentionCount\\":2"));
        assertFalse(result.contains("\\"mentionCount\\":99"));
        assertTrue(result.contains("The food was excellent."));
        assertFalse(result.contains("Invented evidence"));
    }

    @Test
    void returnsZeroWhenFindingHasNoSupportingIds() {
        String result = mapper.sanitizeResult("""
                {
                  "praises": [{
                    "finding": "Positive experience",
                    "mentionCount": 12,
                    "supportingCommentIds": ["C1", "C2"]
                  }]
                }
                """, List.of());

        assertTrue(result.contains("\\"mentionCount\\":0"));
        assertFalse(result.contains("\\"mentionCount\\":12"));
    }

    @Test
    void ignoresMalformedAndOutOfRangeSupportingIds() {
        String result = mapper.sanitizeResult("""
                {
                  "complaints": [{
                    "finding": "Slow service",
                    "mentionCount": 50,
                    "supportingCommentIds": [
                      "C0", "C-1", "C1x", "C999999999999999999999",
                      "C3", "C4", "c1", 1, null
                    ]
                  }]
                }
                """, List.of("Comment one", "Comment two", "Comment three"));

        assertTrue(result.contains("\\"mentionCount\\":1"));
        assertFalse(result.contains("\\"mentionCount\\":50"));
    }

    @Test
    void derivesEvidenceCountsForComplaintsAndCategoryInsights() {
        String result = mapper.sanitizeResult("""
                {
                  "praises": [],
                  "complaints": [{
                    "finding": "Long wait",
                    "supportingCommentIds": ["C1", "C3"]
                  }],
                  "categoryInsights": {
                    "foodAndMenu": [{
                      "finding": "Good taste",
                      "supportingCommentIds": ["C2", "C2"]
                    }],
                    "service": [{
                      "finding": "Friendly staff",
                      "supportingCommentIds": ["C1", "C2", "C3"]
                    }]
                  }
                }
                """, List.of("Comment one", "Comment two", "Comment three"));

        assertTrue(result.contains("\\"finding\\":\\"Long wait\\",\\"mentionCount\\":2"));
        assertTrue(result.contains("\\"finding\\":\\"Good taste\\",\\"mentionCount\\":1"));
        assertTrue(result.contains("\\"finding\\":\\"Friendly staff\\",\\"mentionCount\\":3"));
    }

    @Test
    void preservesNumericMentionCountsWhenReadingLegacyCachedReports() {
        AiSummary summary = new AiSummary();
        summary.setBranchId(UUID.randomUUID());
        summary.setDateFrom(LocalDate.of(2026, 1, 1));
        summary.setDateTo(LocalDate.of(2026, 1, 31));
        summary.setCommentCount(5);
        summary.setResult("""
                {
                  "overallSentiment": "mixed",
                  "praises": [{
                    "finding": "Good food",
                    "mentionCount": 4,
                    "examples": []
                  }],
                  "complaints": [{
                    "finding": "Slow service",
                    "mentionCount": 2,
                    "examples": [],
                    "severity": "medium"
                  }]
                }
                """);

        AiSummaryResponse response = mapper.toResponse(
                summary,
                true,
                List.of("Comment one", "Comment two", "Comment three", "Comment four", "Comment five")
        );

        assertTrue(response.cached());
        assertEquals(4, response.praises().get(0).mentionCount());
        assertEquals(2, response.complaints().get(0).mentionCount());
    }
}
