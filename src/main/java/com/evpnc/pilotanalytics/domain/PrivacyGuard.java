package com.evpnc.pilotanalytics.domain;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Privacy guardrails rejecting raw PII (TCKN, Luhn PAN, phone, IBAN, VIN, email) and raw GPS coordinates.
 */
public final class PrivacyGuard {

    private static final Pattern RE_EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern RE_TCKN = Pattern.compile("^\\d{11}$");
    private static final Pattern RE_TR_PHONE = Pattern.compile("^(\\+?90|0)?5\\d{9}$");
    private static final Pattern RE_VIN = Pattern.compile("^[A-HJ-NPR-Z0-9]{17}$");
    private static final Pattern RE_TR_IBAN = Pattern.compile("^TR\\d{24}$", Pattern.CASE_INSENSITIVE);
    private static final Pattern RE_DIGITS_13_19 = Pattern.compile("^\\d{13,19}$");

    private static final Set<String> FORBIDDEN_FIELD_NAMES = Set.of(
        "lat", "lon", "lng", "latitude", "longitude", "gps", "coordinates",
        "email", "e_mail", "phone", "msisdn", "mobile", "gsm",
        "tckn", "vkn", "national_id", "vin", "plate", "license_plate",
        "full_name", "name", "surname", "address", "iban", "pan", "card_number"
    );

    private PrivacyGuard() {
    }

    /**
     * Raised when raw PII or raw coordinates are supplied where only pseudonymous references are allowed.
     */
    public static final class PrivacyViolationException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public PrivacyViolationException(String message) {
            super(message);
        }
    }

    /**
     * Ensures {@code value} is non-blank and does not match any direct PII pattern.
     *
     * @param value identifier value
     * @param fieldName logical field name for error reporting
     * @return trimmed identifier
     */
    public static String assertPseudonymousId(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new PrivacyViolationException(fieldName + " must be a non-empty pseudonymous identifier");
        }
        String trimmed = value.trim();
        if (RE_EMAIL.matcher(trimmed).find()) {
            throw new PrivacyViolationException(fieldName + " rejected: looks like email address");
        }
        if (isValidTckn(trimmed)) {
            throw new PrivacyViolationException(fieldName + " rejected: looks like Turkish national ID (TCKN)");
        }
        String compact = trimmed.replaceAll("[\\s\\-()]", "");
        if (RE_TR_PHONE.matcher(compact).matches()) {
            throw new PrivacyViolationException(fieldName + " rejected: looks like phone number");
        }
        if (RE_TR_IBAN.matcher(compact).matches()) {
            throw new PrivacyViolationException(fieldName + " rejected: looks like IBAN");
        }
        if (RE_DIGITS_13_19.matcher(compact).matches() && isValidLuhn(compact)) {
            throw new PrivacyViolationException(fieldName + " rejected: looks like payment card PAN");
        }
        if (trimmed.indexOf('_') < 0 && trimmed.indexOf('-') < 0
            && RE_VIN.matcher(trimmed.toUpperCase()).matches()
            && looksLikeVin(trimmed)) {
            throw new PrivacyViolationException(fieldName + " rejected: looks like vehicle VIN");
        }
        return trimmed;
    }

    /**
     * Recursively validates maps and lists contain no forbidden PII or raw GPS keys or values.
     *
     * @param record map/list/value node
     * @param path field path context
     */
    @SuppressWarnings("unchecked")
    public static void assertNoPii(Object record, String path) {
        if (record instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String k = String.valueOf(entry.getKey());
                String lower = k.toLowerCase();
                if (FORBIDDEN_FIELD_NAMES.contains(lower)) {
                    throw new PrivacyViolationException("forbidden PII/GPS field '" + k + "' at " + path);
                }
                Object val = entry.getValue();
                if (val instanceof String s && (lower.contains("id") || lower.contains("ref"))) {
                    assertPseudonymousId(s, path + "." + k);
                }
                assertNoPii(val, path + "." + k);
            }
        } else if (record instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                assertNoPii(list.get(i), path + "[" + i + "]");
            }
        } else if (record instanceof String s && RE_EMAIL.matcher(s).find()) {
            throw new PrivacyViolationException("email literal detected at " + path);
        }
    }

    /**
     * Coarsens raw GPS coordinates into a grid cell reference (~0.01 degree precision).
     *
     * @param lat latitude
     * @param lon longitude
     * @return coarse cell identifier
     */
    public static String coarsenCoordinatesToCell(double lat, double lon) {
        long latBucket = Math.round(lat * 100.0);
        long lonBucket = Math.round(lon * 100.0);
        return "CELL-" + latBucket + "-" + lonBucket;
    }

    static boolean isValidTckn(String candidate) {
        if (!RE_TCKN.matcher(candidate).matches() || candidate.charAt(0) == '0') {
            return false;
        }
        int[] d = new int[11];
        for (int i = 0; i < 11; i++) {
            d[i] = candidate.charAt(i) - '0';
        }
        int oddSum = d[0] + d[2] + d[4] + d[6] + d[8];
        int evenSum = d[1] + d[3] + d[5] + d[7];
        int check10 = Math.floorMod(oddSum * 7 - evenSum, 10);
        if (check10 != d[9]) {
            return false;
        }
        int sum10 = 0;
        for (int i = 0; i < 10; i++) {
            sum10 += d[i];
        }
        return (sum10 % 10) == d[10];
    }

    static boolean isValidLuhn(String digits) {
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int n = digits.charAt(i) - '0';
            if (doubleIt) {
                n *= 2;
                if (n > 9) {
                    n -= 9;
                }
            }
            sum += n;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    private static boolean looksLikeVin(String s) {
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (char ch : s.toCharArray()) {
            if (Character.isLetter(ch)) {
                hasLetter = true;
            } else if (Character.isDigit(ch)) {
                hasDigit = true;
            }
        }
        return hasLetter && hasDigit;
    }
}
