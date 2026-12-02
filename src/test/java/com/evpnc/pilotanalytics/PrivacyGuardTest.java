package com.evpnc.pilotanalytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.evpnc.pilotanalytics.domain.PrivacyGuard;
import com.evpnc.pilotanalytics.domain.PrivacyGuard.PrivacyViolationException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PrivacyGuardTest {

    private static String makeValidTckn(String prefix9) {
        int[] d = new int[9];
        for (int i = 0; i < 9; i++) {
            d[i] = prefix9.charAt(i) - '0';
        }
        int odd = d[0] + d[2] + d[4] + d[6] + d[8];
        int even = d[1] + d[3] + d[5] + d[7];
        int d10 = Math.floorMod(odd * 7 - even, 10);
        int sum10 = d10;
        for (int v : d) {
            sum10 += v;
        }
        int d11 = sum10 % 10;
        return prefix9 + d10 + d11;
    }

    private static String makeLuhnPan(String prefix15) {
        int total = 0;
        for (int idx = 0; idx < prefix15.length(); idx++) {
            int digit = prefix15.charAt(prefix15.length() - 1 - idx) - '0';
            int val = (idx % 2 == 0) ? digit * 2 : digit;
            total += val > 9 ? val - 9 : val;
        }
        int check = (10 - (total % 10)) % 10;
        return prefix15 + check;
    }

    @Test
    void acceptsPseudonymousIds() {
        assertEquals("drv_9f8e7d6c5b", PrivacyGuard.assertPseudonymousId("drv_9f8e7d6c5b", "driver_ref"));
        assertEquals("trip-2026-0001", PrivacyGuard.assertPseudonymousId("trip-2026-0001", "trip_id"));
    }

    @Test
    void rejectsDirectPiiIdentifiers() {
        List<String> badValues = List.of(
            "driver@example.com",
            makeValidTckn("123456789"),
            "+905321234567",
            "05321234567",
            "1HGCM82633A004352",
            "TR330006100519786457841326",
            makeLuhnPan("411111111111111"),
            "   "
        );
        for (String val : badValues) {
            assertThrows(PrivacyViolationException.class,
                () -> PrivacyGuard.assertPseudonymousId(val, "driver_ref"),
                () -> "expected rejection for " + val);
        }
    }

    @Test
    void rejectsRawGpsAndNestedPiiFields() {
        assertThrows(PrivacyViolationException.class,
            () -> PrivacyGuard.assertNoPii(Map.of("trip_id", "trip-1", "lat", 41.0151, "lon", 28.9795), "$"));
        assertThrows(PrivacyViolationException.class,
            () -> PrivacyGuard.assertNoPii(Map.of("trip_id", "trip-1", "nested", Map.of("email", "a@b.com")), "$"));
        String cell = PrivacyGuard.coarsenCoordinatesToCell(41.0151, 28.9795);
        assertTrue(cell.startsWith("CELL-"));
        PrivacyGuard.assertNoPii(Map.of("trip_id", "trip-1", "cell_id", cell), "$");
    }
}
