package com.evpnc.pilotanalytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.evpnc.pilotanalytics.domain.KpiEngine;
import com.evpnc.pilotanalytics.domain.KpiEngine.EvseCandidate;
import com.evpnc.pilotanalytics.domain.PrivacyGuard.PrivacyViolationException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KpiEngineTest {

    @Test
    void unionFindDeduplicationIsOrderIndependent() {
        List<EvseCandidate> cands = List.of(
            new EvseCandidate("EPDK-1", "epdk_list", "ZES", "CELL8-10-20", "DC", 180.0),
            new EvseCandidate("OCPI-1", "ocpi_feed", "zes", "CELL8-10-20", "DC", 180.0),
            new EvseCandidate("HUB-1", "hub_feed", "ZES", "CELL8-10-20", "DC", 178.0),
            new EvseCandidate("TRG-1", "ocpi_feed", "Trugo", "CELL8-10-20", "DC", 180.0)
        );
        List<EvseCandidate> reversed = new ArrayList<>(cands);
        Collections.reverse(reversed);
        Map<String, List<String>> res1 = KpiEngine.deduplicateEvses(cands);
        Map<String, List<String>> res2 = KpiEngine.deduplicateEvses(reversed);
        assertEquals(res1, res2);
        assertEquals(Map.of("EPDK-1", List.of("EPDK-1", "HUB-1", "OCPI-1"), "TRG-1", List.of("TRG-1")), res1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void computeKpis1To7() {
        Map<String, Object> rep = KpiEngine.computeKpis(
            List.of(
                Map.of("session_id", "ses-1", "wait_minutes", 4.0, "cohort", "TREATMENT"),
                Map.of("session_id", "ses-2", "wait_minutes", 8.0, "cohort", "CONTROL")
            ),
            List.of(
                Map.of("trip_id", "trp-1", "planned_minutes", 100.0, "actual_minutes", 110.0,
                    "alternative_offered", true, "alternative_selected", true, "cohort", "TREATMENT")
            ),
            List.of(
                Map.of("driver_ref", "drv-1", "success", true, "cohort", "TREATMENT"),
                Map.of("driver_ref", "drv-2", "success", false, "cohort", "CONTROL")
            ),
            List.of(
                Map.of("session_id", "ses-3", "completed_ad_hoc", true),
                Map.of("session_id", "ses-4", "completed_ad_hoc", false)
            ),
            List.of(
                Map.of("concurrent_vehicles", 1, "avg_power_kw", 160.0),
                Map.of("concurrent_vehicles", 2, "avg_power_kw", 120.0)
            ),
            List.of(
                Map.of("k1_eligible", true, "live_within_15m", true),
                Map.of("k1_eligible", true, "live_within_15m", true),
                Map.of("k1_eligible", true, "live_within_15m", true),
                Map.of("k1_eligible", true, "live_within_15m", false)
            )
        );
        Map<String, Object> ov = (Map<String, Object>) rep.get("overall");
        assertEquals(6.0, ov.get("KPI-1"));
        assertEquals(0.1, ov.get("KPI-2"));
        assertEquals(0.5, ov.get("KPI-3"));
        assertEquals(1.0, ov.get("KPI-4"));
        assertEquals(0.5, ov.get("KPI-5"));
        assertEquals(0.25, ov.get("KPI-6"));
        assertEquals(0.75, ov.get("KPI-7"));
        Map<String, Map<String, Object>> byCohort = (Map<String, Map<String, Object>>) rep.get("by_cohort");
        assertEquals(4.0, byCohort.get("TREATMENT").get("KPI-1"));
        assertEquals(8.0, byCohort.get("CONTROL").get("KPI-1"));
    }

    @Test
    void rejectRawGpsOrPii() {
        assertThrows(PrivacyViolationException.class, () -> KpiEngine.computeKpis(
            List.of(), List.of(Map.of("trip_id", "trp-1", "lat", 41.0, "lon", 29.0)),
            List.of(), List.of(), List.of(), List.of()
        ));
    }

    @Test
    void deduplicateHandlesEmptyDistinctAttributesAndTransitiveChains() {
        assertEquals(Map.of(), KpiEngine.deduplicateEvses(List.of()));
        List<EvseCandidate> cands = List.of(
            new EvseCandidate("Z1", "src", "ZES", "CELL-1", "DC", 150.0),
            new EvseCandidate("Z2", "src", "ZES", "CELL-1", "DC", 154.0),
            new EvseCandidate("Z3", "src", "ZES", "CELL-1", "DC", 158.0),
            new EvseCandidate("Z4", "src", "ZES", "CELL-2", "DC", 150.0),
            new EvseCandidate("Z5", "src", "ZES", "CELL-1", "AC", 150.0),
            new EvseCandidate("Z6", "src", "ZES", "CELL-1", "DC", 200.0)
        );
        Map<String, List<String>> clusters = KpiEngine.deduplicateEvses(cands);
        assertEquals(List.of("Z1", "Z2", "Z3"), clusters.get("Z1"));
        assertEquals(List.of("Z4"), clusters.get("Z4"));
        assertEquals(List.of("Z5"), clusters.get("Z5"));
        assertEquals(List.of("Z6"), clusters.get("Z6"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void computeKpisHandlesEmptySlicesAndNonTypedFields() {
        Map<String, Object> empty = KpiEngine.computeKpis(
            List.of(), List.of(), List.of(), List.of(), List.of(), List.of()
        );
        Map<String, Object> ov = (Map<String, Object>) empty.get("overall");
        assertEquals(0.0, ov.get("KPI-1"));
        assertEquals(0.0, ov.get("KPI-2"));
        assertEquals(0.0, ov.get("KPI-3"));
        assertEquals(0.0, ov.get("KPI-4"));
        assertEquals(0.0, ov.get("KPI-5"));
        assertEquals(0.0, ov.get("KPI-6"));
        assertEquals(0.0, ov.get("KPI-7"));
        assertEquals(Map.of(), empty.get("by_cohort"));

        Map<String, Object> malformed = KpiEngine.computeKpis(
            List.of(Map.of("session_id", "ses-x", "wait_minutes", "bad")),
            List.of(Map.of("trip_id", "trp-x", "planned_minutes", 0.0, "actual_minutes", 10.0,
                "alternative_offered", "yes", "alternative_selected", "yes")),
            List.of(Map.of("driver_ref", "drv-x", "success", "true")),
            List.of(Map.of("session_id", "ses-y", "completed_ad_hoc", "true")),
            List.of(Map.of("concurrent_vehicles", 1, "avg_power_kw", 100.0)),
            List.of(Map.of("k1_eligible", false, "live_within_15m", true))
        );
        Map<String, Object> malformedOv = (Map<String, Object>) malformed.get("overall");
        assertEquals(0.0, malformedOv.get("KPI-1"));
        assertEquals(0.0, malformedOv.get("KPI-6"));
        assertEquals(0.0, malformedOv.get("KPI-7"));
    }
}
