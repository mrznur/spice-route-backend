package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class AiPromptBuilderTest {

    @Test
    void includesEvidenceIdRulesAndSeparatesRatingsFromWrittenComments() {
        AiFeedbackInput input = new AiFeedbackInput(
                new AiFeedbackInput.RatingAggregate(4.25, 4),
                new AiFeedbackInput.RatingAggregate(4.50, 2),
                new AiFeedbackInput.RatingAggregate(3.50, 1),
                new AiFeedbackInput.RatingAggregate(4.00, 1),
                List.of(
                        new AiFeedbackInput.CommentEvidence(
                                "C1", "general", "The food was excellent."
                        ),
                        new AiFeedbackInput.CommentEvidence(
                                "C2", "service", "The staff were helpful."
                        )
                ),
                3
        );

        String prompt = AiPromptBuilder.build(input);

        assertTrue(prompt.contains(
                "Every finding must have at least one valid supporting comment ID."
        ));
        assertTrue(prompt.contains(
                "If no supplied written comment supports a finding, omit that finding."
        ));
        assertTrue(prompt.contains(
                "Numerical ratings alone are not written comments and must never receive evidence IDs."
        ));
        assertTrue(prompt.contains(
                "Do not return mentionCount; the backend calculates it from validated unique IDs."
        ));

        assertTrue(prompt.contains("[C1] [general] The food was excellent."));
        assertTrue(prompt.contains("[C2] [service] The staff were helpful."));
        assertTrue(prompt.contains("3 additional usable written comments were excluded"));
        assertTrue(prompt.contains("OVERALL: average=4.25, count=4"));
        assertTrue(prompt.contains("FOOD: average=4.50, count=2"));
    }
}
