package com.evpnc.pilotanalytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.evpnc.pilotanalytics.domain.DashboardBuilder;
import com.evpnc.pilotanalytics.domain.KpiEngine;
import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator;
import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator.TariffInput;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DashboardBuilderTest {

    @Test
    @SuppressWarnings("unchecked")
    void buildDashboardProducesGoVerdictAndMarkdown() {
        Map<String, Object> k1Rep = Map.of("gates", Map.of(
            "K1", Map.of("status", "PASS"),
            "K1-H", Map.of("status", "PASS")
        ));
        Map<String, Object> kpis = KpiEngine.computeKpis(
            List.of(Map.of("session_id", "s-1", "wait_minutes", 5.0)),
            List.of(Map.of("trip_id", "t-1", "planned_minutes", 100.0, "actual_minutes", 105.0,
                "alternative_offered", true, "alternative_selected", true)),
            List.of(Map.of("driver_ref", "d-1", "success", true)),
            List.of(Map.of("session_id", "s-2", "completed_ad_hoc", true)),
            List.of(
                Map.of("concurrent_vehicles", 1, "avg_power_kw", 160.0),
                Map.of("concurrent_vehicles", 2, "avg_power_kw", 140.0)
            ),
            List.of(Map.of("k1_eligible", true, "live_within_15m", true))
        );
        Map<String, Object> ps = PriceSheetEvaluator.evaluatePriceSheet(List.of(
            new TariffInput("E1", "GUEST", 7.0, 0.0, 25.0, 0.10, 0.20, 10.0)
        ));
        Map<String, Object> dash = DashboardBuilder.buildDashboard("2026-11-30", k1Rep, kpis, ps);
        assertEquals("GO", dash.get("verdict"));
        Map<String, Map<String, Object>> statuses = (Map<String, Map<String, Object>>) dash.get("kpi_statuses");
        assertTrue(statuses.values().stream().allMatch(v -> "PASS".equals(v.get("status"))));
        String md = DashboardBuilder.renderDashboardMarkdown(dash);
        assertTrue(md.startsWith("# Corridor Pilot Dashboard (2026-11-30)"));
    }
}
