package com.evpnc.pilotanalytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator;
import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator.PricingPolicyException;
import com.evpnc.pilotanalytics.domain.PriceSheetEvaluator.TariffInput;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PriceSheetEvaluatorTest {

    @Test
    void adr0006GuestPriceFormula() {
        TariffInput t = new TariffInput("TR*ZES*E1", "HUB", 6.0, 25.0, 25.0, 0.12, 0.20, 9.50);
        assertEquals(9.408, PriceSheetEvaluator.computeGuestPrice(t));
    }

    @Test
    void rejectsMarginAbove20Percent() {
        TariffInput t = new TariffInput("E1", "GUEST", 6.0, 0.0, 25.0, 0.22, 0.20, null);
        assertThrows(PricingPolicyException.class, () -> PriceSheetEvaluator.computeGuestPrice(t));
    }

    @Test
    void flagsEvseExceeding15PercentDirectCardBand() {
        Map<String, Object> report = PriceSheetEvaluator.evaluatePriceSheet(List.of(
            new TariffInput("E1", "GUEST", 7.38, 0.0, 25.0, 0.15, 0.20, 10.0),
            new TariffInput("E2", "GUEST", 8.80, 0.0, 25.0, 0.12, 0.20, 10.0)
        ));
        assertEquals(List.of("E2"), report.get("flagged_evses"));
        assertEquals(1, report.get("flagged_count"));
        assertTrue(Boolean.TRUE.equals(report.get("passes_k8_average")));
    }
}
