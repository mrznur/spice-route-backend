package com.spiceroute.feedback.ai;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AiFeedbackSamplerTest {
    @Test void keepsAllCommentsWhenTheyFit() {
        List<String> comments = List.of("first", "second", "third");
        assertEquals(comments, AiFeedbackSampler.fitWithinBudget(comments, 100));
    }

    @Test void respectsBudgetAndSamplesAcrossTheWholePeriod() {
        List<String> comments = java.util.stream.IntStream.range(0, 100)
                .mapToObj(i -> "feedback-" + i + "-xxxxxxxx").toList();
        List<String> selected = AiFeedbackSampler.fitWithinBudget(comments, 220);
        assertFalse(selected.isEmpty());
        assertTrue(selected.stream().mapToInt(String::length).sum() <= 220);
        assertTrue(comments.indexOf(selected.get(0)) < 10);
        assertTrue(comments.indexOf(selected.get(selected.size() - 1)) > 80);
    }

    @Test void handlesInvalidAndEmptyInput() {
        assertEquals(List.of(), AiFeedbackSampler.fitWithinBudget(null, 100));
        assertEquals(List.of(), AiFeedbackSampler.fitWithinBudget(List.of("x"), 0));
    }
}
