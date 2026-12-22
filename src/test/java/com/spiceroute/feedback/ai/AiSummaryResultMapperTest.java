package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.util.List;
import org.junit.jupiter.api.Test;

class AiSummaryResultMapperTest {
    private final AiSummaryResultMapper mapper = new AiSummaryResultMapper();

    @Test
    void sanitizesPiiAndClampsUnsupportedMentionCounts() {
        String result = mapper.sanitizeResult("""
                {
                  "overallSentiment": "POSITIVE",
                  "executiveOverview": "Call 01712345678",
                  "praises": [{
                    "finding": "My name is John Doe",
                    "mentionCount": 99,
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
        assertTrue(result.contains("The food was excellent."));
        assertFalse(result.contains("Invented evidence"));
    }
}
