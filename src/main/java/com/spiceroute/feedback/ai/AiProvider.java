package com.spiceroute.feedback.ai;

/**
 * Provider-independent contract for AI text generation.
 *
 * Implementations may connect to NVIDIA, Gemini, or other providers.
 */
public interface AiProvider {

    AiGenerationResult generate(String prompt);
}
