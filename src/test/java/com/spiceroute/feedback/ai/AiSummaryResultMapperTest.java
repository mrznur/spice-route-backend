package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.List;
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

        assertTrue(result.contains("\"overallSentiment\":\"positive\""));
        assertFalse(result.contains("01712345678"));
        assertFalse(result.contains("John Doe"));
        assertFalse(result.contains("customer@example.com"));
        assertTrue(result.contains("\"mentionCount\":2"));
        assertFalse(result.contains("\"mentionCount\":99"));
        assertTrue(result.contains("The food was excellent."));
        assertFalse(result.contains("Invented evidence"));
    }
}
