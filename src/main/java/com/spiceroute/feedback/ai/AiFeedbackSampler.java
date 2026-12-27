package com.spiceroute.feedback.ai;

import java.util.ArrayList;
import java.util.List;

final class AiFeedbackSampler {
    private AiFeedbackSampler() {}

    static List<String> fitWithinBudget(List<String> comments, int maxCharacters) {
        if (comments == null || comments.isEmpty() || maxCharacters <= 0) return List.of();
        int total = comments.stream().mapToInt(String::length).sum();
        if (total <= maxCharacters) return List.copyOf(comments);

        int average = Math.max(1, total / comments.size());
        int targetCount = Math.max(1, Math.min(comments.size(), maxCharacters / average));
        boolean[] selected = new boolean[comments.size()];
        List<Integer> indices = new ArrayList<>();
        int used = 0;

        for (int slot = 0; slot < targetCount; slot++) {
            int index = Math.min(comments.size() - 1,
                    (int) (((long) slot * comments.size()) / targetCount));
            selected[index] = true;
            if (comments.get(index).length() <= maxCharacters - used) {
                indices.add(index);
                used += comments.get(index).length();
            }
        }
        for (int i = 0; i < comments.size(); i++) {
            if (!selected[i] && comments.get(i).length() <= maxCharacters - used) {
                indices.add(i);
                used += comments.get(i).length();
            }
        }
        indices.sort(Integer::compareTo);
        return indices.stream().map(comments::get).toList();
    }
}
