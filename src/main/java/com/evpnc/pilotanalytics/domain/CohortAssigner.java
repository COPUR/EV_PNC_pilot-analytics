package com.evpnc.pilotanalytics.domain;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Deterministic HMAC-SHA256 experiment cohort assigner ("CONTROL" vs "TREATMENT").
 */
public final class CohortAssigner {

    private CohortAssigner() {
    }

    /**
     * Deterministically assigns a pseudonymous driver reference to CONTROL or TREATMENT.
     *
     * @param driverRef pseudonymous driver identifier (rejected if raw PII)
     * @param secretKey experiment HMAC key bytes
     * @return {@code "CONTROL"} or {@code "TREATMENT"}
     */
    public static String assignCohort(String driverRef, byte[] secretKey) {
        String safeRef = PrivacyGuard.assertPseudonymousId(driverRef, "driver_ref");
        if (secretKey == null || secretKey.length == 0) {
            throw new IllegalArgumentException("secretKey must not be empty");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretKey, "HmacSHA256"));
            byte[] digest = mac.doFinal(safeRef.getBytes(StandardCharsets.UTF_8));
            int bucket = Byte.toUnsignedInt(digest[0]) & 1;
            return bucket == 0 ? "CONTROL" : "TREATMENT";
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable", ex);
        }
    }

    /**
     * Convenience overload accepting UTF-8 secret key text.
     *
     * @param driverRef pseudonymous driver identifier
     * @param secretKey HMAC key string
     * @return cohort name
     */
    public static String assignCohort(String driverRef, String secretKey) {
        return assignCohort(driverRef, secretKey == null ? null : secretKey.getBytes(StandardCharsets.UTF_8));
    }
}
