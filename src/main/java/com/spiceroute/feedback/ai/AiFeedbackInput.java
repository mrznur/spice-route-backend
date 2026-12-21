package com.spiceroute.feedback.ai;

import java.util.List;

record AiFeedbackInput(
        RatingAggregate overall,
        RatingAggregate food,
        RatingAggregate service,
        RatingAggregate ambience,
        List<CommentEvidence> comments,
        int excludedCommentCount
) {
    AiFeedbackInput(
            RatingAggregate overall,
            RatingAggregate food,
            RatingAggregate service,
            RatingAggregate ambience,
            List<CommentEvidence> comments
    ) {
        this(
                overall,
                food,
                service,
                ambience,
                comments,
                0
        );
    }

    record RatingAggregate(
            double averageRating,
            int ratingCount
    ) {}

    record CommentEvidence(
            String id,
            String category,
            String text
    ) {}
}
