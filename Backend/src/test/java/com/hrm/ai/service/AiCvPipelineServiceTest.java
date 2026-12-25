package com.hrm.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.configuration.service.ConfigurationService;
import com.hrm.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiCvPipelineServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final GeminiClientService gemini = mock(GeminiClientService.class);
    private final ConfigurationService configuration = mock(ConfigurationService.class);
    private AiCvPipelineService service;

    @BeforeEach
    void setUp() {
        service = new AiCvPipelineService(null, null, null, null,
                new AiCvScoringService(mapper, configuration, mock(AiTextSafetyService.class)),
                gemini, configuration, mapper);
        when(gemini.callGeminiJson(anyString(), anyInt(), anyInt())).thenReturn(Mono.just("raw"));
    }

    @Test
    void asksAgainOnlyForCriteriaTheModelSkipped() throws Exception {
        when(gemini.extractTextFromGeminiResponse("raw")).thenReturn(output("C1"), output("C2"));

        JsonNode merged = mapper.readTree(service.extractEvidence(criteria(), "CV"));

        assertEquals(2, merged.path("criteria_evidence").size());
        verify(gemini, times(2)).callGeminiJson(anyString(), anyInt(), anyInt());
        verify(gemini).callGeminiJson(argThat(prompt -> !prompt.contains("MySQL")), anyInt(), anyInt());
    }

    @Test
    void failsInsteadOfScoringZeroWhenCriteriaStayMissing() {
        when(gemini.extractTextFromGeminiResponse("raw")).thenReturn(
                output("C1"), "{\"schema_version\":\"1.0\",\"criteria_evidence\":[]}");

        assertThrows(AppException.class, () -> service.extractEvidence(criteria(), "CV"));
    }

    private JsonNode criteria() throws Exception {
        return mapper.readTree("[{\"id\":\"C1\",\"name\":\"MySQL\"},{\"id\":\"C2\",\"name\":\"Java\"}]");
    }

    private String output(String id) {
        return "{\"schema_version\":\"1.0\",\"criteria_evidence\":[{\"criteria_id\":\"" + id
                + "\",\"candidates\":[],\"missing\":\"\"}],\"consistency_notes\":[]}";
    }
}
