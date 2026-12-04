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
import org.springframework.test.web.servlet.MvcResult;

/**
 * End-to-end HTTP walking-skeleton smoke test exercising health probes, KPI evaluation,
 * ADR-0006 price-sheet evaluation, and GO dashboard synthesis through Spring MVC.
 */
@SpringBootTest(classes = PilotAnalyticsApplication.class)
@AutoConfigureMockMvc
class PilotAnalyticsSmokeTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void endToEndPilotAnalyticsSmokeFlowProducesGoDashboard() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/readiness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));

        String kpiRequestBody = """
            {
              "sessions": [
                {"session_id": "ses-smoke-1", "wait_minutes": 5.0, "cohort": "TREATMENT"}
              ],
              "trips": [
                {
                  "trip_id": "trp-smoke-1",
                  "planned_minutes": 100.0,
                  "actual_minutes": 105.0,
                  "alternative_offered": true,
                  "alternative_selected": true,
                  "cohort": "TREATMENT"
                }
              ],
              "pncAttempts": [
                {"driver_ref": "drv-smoke-1", "success": true, "cohort": "TREATMENT"}
              ],
              "guestOffers": [
                {"session_id": "ses-smoke-2", "completed_ad_hoc": true}
              ],
              "powerSharingSamples": [
                {"concurrent_vehicles": 1, "avg_power_kw": 160.0},
                {"concurrent_vehicles": 2, "avg_power_kw": 140.0}
              ],
              "coverageRecords": [
                {"k1_eligible": true, "live_within_15m": true}
              ]
            }
            """;

        MvcResult kpisResult = mockMvc.perform(post("/api/v1/pilot/kpis")
                .contentType(MediaType.APPLICATION_JSON)
                .content(kpiRequestBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.overall['KPI-1']").value(5.0))
            .andExpect(jsonPath("$.overall['KPI-2']").value(0.05))
            .andExpect(jsonPath("$.overall['KPI-6']").value(0.125))
            .andExpect(jsonPath("$.overall['KPI-7']").value(1.0))
            .andReturn();

        String priceSheetRequestBody = """
            [
              {
                "evseUid": "TR*ZES*SMOKE1",
                "channel": "GUEST",
                "b2bEnergyTlKwh": 7.0,
                "nonEnergyComponentsTl": 0.0,
                "referenceSessionKwh": 25.0,
                "margin": 0.10,
                "vat": 0.20,
                "directCardPriceTlKwh": 10.0
              }
            ]
            """;

        MvcResult priceSheetResult = mockMvc.perform(post("/api/v1/pilot/price-sheet")
                .contentType(MediaType.APPLICATION_JSON)
                .content(priceSheetRequestBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.flagged_count").value(0))
            .andExpect(jsonPath("$.passes_k8_average").value(true))
            .andReturn();

        String dashboardRequestBody = """
            {
              "asOf": "2026-11-30",
              "k1Report": {
                "gates": {
                  "K1": {"status": "PASS"},
                  "K1-H": {"status": "PASS"}
                }
              },
              "kpis": %s,
              "priceSheet": %s
            }
            """.formatted(
                kpisResult.getResponse().getContentAsString(),
                priceSheetResult.getResponse().getContentAsString()
            );

        mockMvc.perform(post("/api/v1/pilot/dashboard")
                .contentType(MediaType.APPLICATION_JSON)
                .content(dashboardRequestBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.as_of").value("2026-11-30"))
            .andExpect(jsonPath("$.verdict").value("GO"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-1'].status").value("PASS"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-2'].status").value("PASS"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-3'].status").value("PASS"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-4'].status").value("PASS"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-5'].status").value("PASS"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-6'].status").value("PASS"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-7'].status").value("PASS"))
            .andExpect(jsonPath("$.price_sheet.passes_k8_average").value(true));
    }

    @Test
    void emptyKpiRequestDefaultsSlicesAndFailingGateProducesHold() throws Exception {
        MvcResult emptyKpis = mockMvc.perform(post("/api/v1/pilot/kpis")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.overall['KPI-1']").value(0.0))
            .andExpect(jsonPath("$.overall['KPI-7']").value(0.0))
            .andReturn();

        String holdDashboardBody = """
            {
              "asOf": "2026-11-30",
              "k1Report": {
                "gates": {
                  "K1": {"status": "FAIL"},
                  "K1-H": {"status": "OPEN"}
                }
              },
              "kpis": %s,
              "priceSheet": {"passes_k8_average": false}
            }
            """.formatted(emptyKpis.getResponse().getContentAsString());

        mockMvc.perform(post("/api/v1/pilot/dashboard")
                .contentType(MediaType.APPLICATION_JSON)
                .content(holdDashboardBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.verdict").value("HOLD"))
            .andExpect(jsonPath("$.kpi_statuses['KPI-7'].status").value("FAIL"));
    }

    @Test
    void pricingPolicyViolationReturnsRfc9457ProblemDetail() throws Exception {
        String invalidMarginBody = """
            [
              {
                "evseUid": "TR*ZES*SMOKE2",
                "channel": "GUEST",
                "b2bEnergyTlKwh": 7.0,
                "nonEnergyComponentsTl": 0.0,
                "referenceSessionKwh": 25.0,
                "margin": 0.25,
                "vat": 0.20,
                "directCardPriceTlKwh": 10.0
              }
            ]
            """;

        mockMvc.perform(post("/api/v1/pilot/price-sheet")
                .contentType(MediaType.APPLICATION_JSON)
                .content(invalidMarginBody))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.title").value("Domain Guardrail Violation"))
            .andExpect(jsonPath("$.type").value("https://evpnc.example/problems/domain-guardrail-violation"));
    }
}
