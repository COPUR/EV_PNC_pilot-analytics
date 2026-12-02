package com.evpnc.pilotanalytics.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pure domain KPI aggregator (KPI-1..KPI-7) and order-independent Union-Find EVSE deduplicator.
 */
public final class KpiEngine {

    private KpiEngine() {
    }

    /**
     * Multi-source EVSE observation merged by operator + coarse cell + power class/tolerance.
     */
    public record EvseCandidate(
        String evseUid,
        String source,
        String operatorName,
        String cellId,
        String currentType,
        double maxPowerKw
    ) {
    }

    /**
     * Deduplicates EVSE observations into sorted clusters keyed by each cluster's lexicographical min UID.
     *
     * @param candidates input candidates in arbitrary order
     * @return canonical clusters sorted by representative UID
     */
    public static Map<String, List<String>> deduplicateEvses(List<EvseCandidate> candidates) {
        if (candidates.isEmpty()) {
            return Map.of();
        }
        List<EvseCandidate> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparing(EvseCandidate::evseUid));

        int n = sorted.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (samePhysicalEvse(sorted.get(i), sorted.get(j))) {
                    union(parent, i, j);
                }
            }
        }
        Map<Integer, List<String>> groups = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            int root = find(parent, i);
            groups.computeIfAbsent(root, k -> new ArrayList<>()).add(sorted.get(i).evseUid());
        }
        Map<String, List<String>> out = new TreeMap<>();
        for (List<String> g : groups.values()) {
            Collections.sort(g);
            out.put(g.get(0), g);
        }
        return out;
    }

    /**
     * Computes overall and per-cohort KPI-1 through KPI-7 after strict PII/GPS validation.
     *
     * @param sessions session wait observations
     * @param trips trip delay and alternative selection observations
     * @param pncAttempts Plug&Charge attempt observations
     * @param guestOffers guest payment conversion observations
     * @param powerSharingSamples concurrent power-sharing telemetry samples
     * @param coverageRecords live 15m status freshness observations
     * @return report containing {@code overall} and {@code by_cohort}
     */
    public static Map<String, Object> computeKpis(
        List<Map<String, Object>> sessions,
        List<Map<String, Object>> trips,
        List<Map<String, Object>> pncAttempts,
        List<Map<String, Object>> guestOffers,
        List<Map<String, Object>> powerSharingSamples,
        List<Map<String, Object>> coverageRecords
    ) {
        PrivacyGuard.assertNoPii(sessions, "sessions");
        PrivacyGuard.assertNoPii(trips, "trips");
        PrivacyGuard.assertNoPii(pncAttempts, "pnc_attempts");
        PrivacyGuard.assertNoPii(guestOffers, "guest_offers");
        PrivacyGuard.assertNoPii(powerSharingSamples, "power_sharing_samples");
        PrivacyGuard.assertNoPii(coverageRecords, "coverage_records");

        Map<String, Object> overall = computeSlice(
            sessions, trips, pncAttempts, guestOffers, powerSharingSamples, coverageRecords
        );
        Map<String, Map<String, Object>> byCohort = new TreeMap<>();
        for (String cohort : List.of("CONTROL", "TREATMENT")) {
            List<Map<String, Object>> cs = filterCohort(sessions, cohort);
            List<Map<String, Object>> ct = filterCohort(trips, cohort);
            List<Map<String, Object>> cp = filterCohort(pncAttempts, cohort);
            List<Map<String, Object>> cg = filterCohort(guestOffers, cohort);
            List<Map<String, Object>> cps = filterCohort(powerSharingSamples, cohort);
            List<Map<String, Object>> cc = filterCohort(coverageRecords, cohort);
            if (!cs.isEmpty() || !ct.isEmpty() || !cp.isEmpty() || !cg.isEmpty()) {
                byCohort.put(cohort, computeSlice(cs, ct, cp, cg, cps, cc));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("overall", overall);
        out.put("by_cohort", byCohort);
        return out;
    }

    private static Map<String, Object> computeSlice(
        List<Map<String, Object>> sessions,
        List<Map<String, Object>> trips,
        List<Map<String, Object>> pncAttempts,
        List<Map<String, Object>> guestOffers,
        List<Map<String, Object>> powerSamples,
        List<Map<String, Object>> coverage
    ) {
        double kpi1 = sessions.stream()
            .mapToDouble(m -> toDouble(m.get("wait_minutes")))
            .average().orElse(0.0);

        double kpi2 = trips.stream()
            .filter(m -> toDouble(m.get("planned_minutes")) > 0.0)
            .mapToDouble(m -> (toDouble(m.get("actual_minutes")) - toDouble(m.get("planned_minutes")))
                / toDouble(m.get("planned_minutes")))
            .average().orElse(0.0);

        long pncOk = pncAttempts.stream().filter(m -> toBool(m.get("success"))).count();
        double kpi3 = pncAttempts.isEmpty() ? 0.0 : (double) pncOk / pncAttempts.size();

        long offered = trips.stream().filter(m -> toBool(m.get("alternative_offered"))).count();
        long selected = trips.stream().filter(m -> toBool(m.get("alternative_offered"))
            && toBool(m.get("alternative_selected"))).count();
        double kpi4 = offered == 0 ? 0.0 : (double) selected / offered;

        long guestDone = guestOffers.stream().filter(m -> toBool(m.get("completed_ad_hoc"))).count();
        double kpi5 = guestOffers.isEmpty() ? 0.0 : (double) guestDone / guestOffers.size();

        double singleAvg = powerSamples.stream()
            .filter(m -> toDouble(m.get("concurrent_vehicles")) <= 1.0)
            .mapToDouble(m -> toDouble(m.get("avg_power_kw")))
            .average().orElse(0.0);
        double multiAvg = powerSamples.stream()
            .filter(m -> toDouble(m.get("concurrent_vehicles")) > 1.0)
            .mapToDouble(m -> toDouble(m.get("avg_power_kw")))
            .average().orElse(0.0);
        double kpi6 = singleAvg > 0.0 && multiAvg > 0.0 ? (singleAvg - multiAvg) / singleAvg : 0.0;

        long elig = coverage.stream().filter(m -> toBool(m.get("k1_eligible"))).count();
        long live = coverage.stream().filter(m -> toBool(m.get("k1_eligible"))
            && toBool(m.get("live_within_15m"))).count();
        double kpi7 = elig == 0 ? 0.0 : (double) live / elig;

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("KPI-1", round4(kpi1));
        m.put("KPI-2", round4(kpi2));
        m.put("KPI-3", round4(kpi3));
        m.put("KPI-4", round4(kpi4));
        m.put("KPI-5", round4(kpi5));
        m.put("KPI-6", round4(kpi6));
        m.put("KPI-7", round4(kpi7));
        return m;
    }

    private static List<Map<String, Object>> filterCohort(List<Map<String, Object>> items, String cohort) {
        if (items == null) {
            return List.of();
        }
        return items.stream().filter(m -> cohort.equals(m.get("cohort"))).toList();
    }

    private static boolean samePhysicalEvse(EvseCandidate a, EvseCandidate b) {
        return a.operatorName().trim().toLowerCase(Locale.ROOT)
            .equals(b.operatorName().trim().toLowerCase(Locale.ROOT))
            && a.cellId().equals(b.cellId())
            && a.currentType().equalsIgnoreCase(b.currentType())
            && Math.abs(a.maxPowerKw() - b.maxPowerKw()) <= 5.0;
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[rb] = ra;
        }
    }

    private static double toDouble(Object v) {
        if (v instanceof Number num) {
            return num.doubleValue();
        }
        return 0.0;
    }

    private static boolean toBool(Object v) {
        return v instanceof Boolean b && b;
    }

    private static double round4(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
