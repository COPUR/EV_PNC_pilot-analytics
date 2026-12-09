package com.evpnc.pilotanalytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.evpnc.pilotanalytics.domain.CohortAssigner;
import com.evpnc.pilotanalytics.domain.PrivacyGuard.PrivacyViolationException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CohortAssignerTest {

    @Test
    void deterministicHmacAssignment() {
        String key = "pilot-secret-key";
        String first = CohortAssigner.assignCohort("drv_abc123", key);
        String second = CohortAssigner.assignCohort("drv_abc123", key);
        assertEquals(first, second);
        assertTrue("CONTROL".equals(first) || "TREATMENT".equals(first));
    }

    @Test
    void roughlyBalancedSplit() {
        int treatment = 0;
        for (int i = 0; i < 400; i++) {
            String ref = String.format("drv_%04d", i);
            if ("TREATMENT".equals(CohortAssigner.assignCohort(ref, "pilot-secret-key"))) {
                treatment++;
            }
        }
        assertTrue(treatment > 150 && treatment < 250, "treatment count=" + treatment);
    }

    @Test
    void rejectsPiiAsDriverRef() {
        assertThrows(PrivacyViolationException.class,
            () -> CohortAssigner.assignCohort("user@example.com", "secret"));
    }

    @Test
    void rejectsNullOrEmptySecretKeyAndMatchesByteArrayOverload() {
        assertThrows(IllegalArgumentException.class,
            () -> CohortAssigner.assignCohort("drv_abc123", (String) null));
        assertThrows(IllegalArgumentException.class,
            () -> CohortAssigner.assignCohort("drv_abc123", ""));
        assertThrows(IllegalArgumentException.class,
            () -> CohortAssigner.assignCohort("drv_abc123", (byte[]) null));
        assertThrows(IllegalArgumentException.class,
            () -> CohortAssigner.assignCohort("drv_abc123", new byte[0]));

        String key = "pilot-secret-key";
        assertEquals(
            CohortAssigner.assignCohort("drv_abc123", key),
            CohortAssigner.assignCohort("drv_abc123", key.getBytes(StandardCharsets.UTF_8))
        );
    }
}
