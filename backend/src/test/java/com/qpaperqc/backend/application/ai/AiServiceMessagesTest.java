package com.qpaperqc.backend.application.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class AiServiceMessagesTest {

    @Test
    void namesOfTheEngineNeverReachTheScreen() {
        String[] samples = {
                "models/gemini-2.5-flash is not found for API version v1beta",
                "Quota exceeded for quota metric 'Generate Content API requests per minute' of service 'generativelanguage.googleapis.com'",
                "API key not valid. Please pass a valid API key. See https://ai.google.dev/gemini-api/docs",
                "Gemini is overloaded, please try again later",
        };
        for (String sample : samples) {
            String shown = AiServiceMessages.neutral(sample);
            assertFalse(shown.toLowerCase().contains("gemini"), shown);
            assertFalse(shown.toLowerCase().contains("google"), shown);
        }
        assertEquals("the AI model is not found for API version v1beta", AiServiceMessages.neutral(samples[0]));
        assertEquals("The service is busy", AiServiceMessages.neutral("The service is busy"));
    }
}
