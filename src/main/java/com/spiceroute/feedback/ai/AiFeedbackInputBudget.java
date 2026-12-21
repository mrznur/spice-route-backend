package com.spiceroute.feedback.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Selects whole customer comments deterministically while keeping
 * the complete AI prompt within a configured character budget.
 */
final class AiFeedbackInputBudget {

    private static final List<String> CATEGORY_ORDER = List.of(
            "general",
            "food",
            "service",
            "ambience"
    );

    private AiFeedbackInputBudget() {}

    static AiFeedbackInput select(
            AiFeedbackInput source,
            int maxPromptCharacters
    ) {
        if (maxPromptCharacters <= 0) {
            throw new IllegalArgumentException(
                    "AI input character budget must be positive"
            );
        }

        Map<String, List<AiFeedbackInput.CommentEvidence>> grouped =
                new LinkedHashMap<>();

        for (String category : CATEGORY_ORDER) {
            grouped.put(category, new ArrayList<>());
        }

        for (AiFeedbackInput.CommentEvidence comment : source.comments()) {
            grouped.computeIfAbsent(
                    comment.category(),
                    ignored -> new ArrayList<>()
            ).add(comment);
        }

        List<AiFeedbackInput.CommentEvidence> selected =
                new ArrayList<>();

        Map<String, Integer> positions = new LinkedHashMap<>();

        grouped.keySet().forEach(category -> positions.put(category, 0));

        int total = source.comments().size();
        boolean progress;

        do {
            progress = false;

            for (String category : grouped.keySet()) {
                List<AiFeedbackInput.CommentEvidence> categoryComments =
                        grouped.get(category);

                int position = positions.get(category);

                if (position >= categoryComments.size()) {
                    continue;
                }

                AiFeedbackInput.CommentEvidence candidate =
                        categoryComments.get(position);

                positions.put(category, position + 1);
                progress = true;

                List<AiFeedbackInput.CommentEvidence> trial =
                        new ArrayList<>(selected);

                trial.add(candidate);

                AiFeedbackInput trialInput = createInput(
                        source,
                        trial,
                        total - trial.size()
                );

                if (AiPromptBuilder.build(trialInput).length()
                        <= maxPromptCharacters) {
                    selected.add(candidate);
                }
            }
        } while (progress);

        AiFeedbackInput result = createInput(
                source,
                selected,
                total - selected.size()
        );

        if (AiPromptBuilder.build(result).length() > maxPromptCharacters) {
            throw new IllegalStateException(
                    "Fixed AI prompt exceeds configured input character budget"
            );
        }

        return result;
    }

    private static AiFeedbackInput createInput(
            AiFeedbackInput source,
            List<AiFeedbackInput.CommentEvidence> comments,
            int excludedCount
    ) {
        List<AiFeedbackInput.CommentEvidence> identified =
                new ArrayList<>(comments.size());

        for (int i = 0; i < comments.size(); i++) {
            AiFeedbackInput.CommentEvidence comment = comments.get(i);

            identified.add(new AiFeedbackInput.CommentEvidence(
                    "C" + (i + 1),
                    comment.category(),
                    comment.text()
            ));
        }

        return new AiFeedbackInput(
                source.overall(),
                source.food(),
                source.service(),
                source.ambience(),
                List.copyOf(identified),
                excludedCount
        );
    }
}
