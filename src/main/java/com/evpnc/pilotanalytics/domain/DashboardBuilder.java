package com.evpnc.pilotanalytics.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure domain executive dashboard builder combining K1, KPI-1..7, and K8 price-sheet statuses into GO/HOLD verdict.
 */
public final class DashboardBuilder {

    private DashboardBuilder() {
    }

    /**
     * Evaluates pilot gate statuses and produces the executive dashboard payload.
     *
     * @param asOf ISO date string
     * @param k1Report K1/K1-H gates payload
     * @param kpis KPI-1..7 overall/cohort payload
     * @param priceSheet K8 price sheet evaluation payload
     * @return dashboard summary map
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> buildDashboard(
        String asOf,
        Map<String, Object> k1Report,
        Map<String, Object> kpis,
        Map<String, Object> priceSheet
    ) {
        Map<String, Object> overall = (Map<String, Object>) kpis.getOrDefault("overall", Map.of());
        Map<String, Map<String, Object>> kpiStatuses = new LinkedHashMap<>();

        addStatus(kpiStatuses, "KPI-1", toDouble(overall.get("KPI-1")) <= 10.0, overall.get("KPI-1"));
        addStatus(kpiStatuses, "KPI-2", toDouble(overall.get("KPI-2")) <= 0.15, overall.get("KPI-2"));
        addStatus(kpiStatuses, "KPI-3", toDouble(overall.get("KPI-3")) >= 0.40, overall.get("KPI-3"));
        addStatus(kpiStatuses, "KPI-4", toDouble(overall.get("KPI-4")) >= 0.30, overall.get("KPI-4"));
        addStatus(kpiStatuses, "KPI-5", toDouble(overall.get("KPI-5")) >= 0.30, overall.get("KPI-5"));
        addStatus(kpiStatuses, "KPI-6", toDouble(overall.get("KPI-6")) <= 0.35, overall.get("KPI-6"));
        addStatus(kpiStatuses, "KPI-7", toDouble(overall.get("KPI-7")) >= 0.70, overall.get("KPI-7"));

        Map<String, Object> gates = (Map<String, Object>) k1Report.getOrDefault("gates", Map.of());
        boolean k1Pass = "PASS".equals(String.valueOf(((Map<?, ?>) gates.getOrDefault("K1", Map.of())).get("status")));
        boolean k8Pass = Boolean.TRUE.equals(priceSheet.get("passes_k8_average"));
        boolean allKpisPass = kpiStatuses.values().stream().allMatch(v -> "PASS".equals(v.get("status")));

        String verdict = (k1Pass && k8Pass && allKpisPass) ? "GO" : "HOLD";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("as_of", asOf);
        out.put("verdict", verdict);
        out.put("kpi_statuses", kpiStatuses);
        out.put("k1_gates", gates);
        out.put("price_sheet", priceSheet);
        return out;
    }

    /**
     * Renders a Markdown dashboard report from {@link #buildDashboard} output.
     *
     * @param dash dashboard map
     * @return formatted Markdown report
     */
    public static String renderDashboardMarkdown(Map<String, Object> dash) {
        return "# Corridor Pilot Dashboard (" + dash.get("as_of") + ")\n\n"
            + "**Verdict:** " + dash.get("verdict") + "\n";
    }

    private static void addStatus(
        Map<String, Map<String, Object>> statuses,
        String name,
        boolean pass,
        Object val
    ) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("status", pass ? "PASS" : "FAIL");
        entry.put("value", val);
        statuses.put(name, entry);
    }

    private static double toDouble(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        return 0.0;
    }
}
