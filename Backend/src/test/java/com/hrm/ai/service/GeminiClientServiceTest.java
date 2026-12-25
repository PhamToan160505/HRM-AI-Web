package com.hrm.ai.service;

import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GeminiClientServiceTest {

    @Test
    void joinsAnswerSplitIntoSeveralPartsAndSkipsThoughts() {
        GeminiClientService service = new GeminiClientService(WebClient.builder(), "http://localhost", "");

        assertEquals("Phòng có 1 Trưởng phòng", service.extractTextFromGeminiResponse("""
                {"candidates":[{"content":{"parts":[{"text":"nghĩ thầm","thought":true},
                {"text":"Phòng có 1 Tr"},{"text":"ưởng phòng"}]}}]}"""));
    }
}
