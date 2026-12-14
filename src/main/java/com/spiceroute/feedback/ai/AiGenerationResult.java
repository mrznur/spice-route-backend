package com.spiceroute.feedback.ai;

/**
 * Standardized result returned by every AI provider.
 */
public record AiGenerationResult(
        String text,
        int inputTokens,
        int outputTokens
) {}
