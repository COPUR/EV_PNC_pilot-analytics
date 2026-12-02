package com.evpnc.pilotanalytics;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.evpnc.pilotanalytics.adapter.PilotAnalyticsApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(classes = PilotAnalyticsApplication.class)
@AutoConfigureMockMvc
class PilotAnalyticsWebTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void actuatorLivenessAndReadinessUp() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void piiViolationReturnsRfc9457ProblemDetail() throws Exception {
        String body = "{\"trips\":[{\"trip_id\":\"t1\",\"lat\":41.0,\"lon\":29.0}]}";
        mockMvc.perform(post("/api/v1/pilot/kpis")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Domain Guardrail Violation"));
    }
}
