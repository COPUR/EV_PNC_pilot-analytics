package com.evpnc.pilotanalytics.domain;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Pure domain K1 / K1-H corridor coverage evidence counter matching evidence/k1_count semantics.
 */
public final class K1CountEngine {

    private static final int K1_TOTAL_MIN = 120;
    private static final int K1_DC_MIN = 45;
    private static final Set<String> VALID_CHANNELS = Set.of("HUB", "BILATERAL_OCPI", "GUEST");
    private static final Set<String> VALID_STATUSES = Set.of("confirmed", "offered", "claimed");

    private K1CountEngine() {
    }

    /**
     * Raised when channel CSV or corridor index JSON fails validation.
     */
    public static final class K1InputException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public K1InputException(String message) {
            super(message);
        }
    }

    /**
     * Corridor EVSE index metadata entry.
     */
    public record IndexEntry(
        String evseUid,
        double maxPowerKw,
        String powerType,
        List<String> families,
        boolean k1Evidence,
        String source
    ) {
    }

    /**
     * Corridor index aggregate loaded from JSON.
     */
    public record CorridorIndex(
        String geometryVersion,
        String geometryQuality,
        List<IndexEntry> entries
    ) {
    }

    /**
     * One confirmed/offered/claimed channel evidence row from channels CSV.
     */
    public record ChannelRow(
        String evseUid,
        String channel,
        String status,
        String hub,
        String evidenceRef,
        String evidenceDate
    ) {
    }

    /**
     * Structured K1 / K1-H report returned by {@link #buildReport}.
     */
    public record K1Report(
        Map<String, Integer> totals,
        Map<String, Map<String, Integer>> byChannel,
        Map<String, Object> hubDetail,
        Map<String, Map<String, Integer>> byFamily,
        Map<String, Integer> byPowerClass,
        Map<String, Integer> potential,
        Map<String, List<String>> excluded,
        Map<String, Object> k1h,
        Map<String, Map<String, Object>> gates,
        List<String> warnings
    ) {
    }

    /**
     * Parses and validates a channel evidence CSV file.
     *
     * @param csvPath CSV path
     * @return parsed rows
     */
    public static List<ChannelRow> readChannels(Path csvPath) {
        List<String> lines;
        try {
            lines = Files.readAllLines(csvPath);
        } catch (IOException ex) {
            throw new K1InputException("unable to read " + csvPath + ": " + ex.getMessage());
        }
        if (lines.isEmpty()) {
            throw new K1InputException("missing columns in " + csvPath);
        }
        String[] headers = splitCsvLine(lines.get(0));
        Map<String, Integer> colIdx = new LinkedHashMap<>();
        for (int i = 0; i < headers.length; i++) {
            colIdx.put(headers[i].trim(), i);
        }
        for (String req : List.of("evse_uid", "channel", "status", "hub", "evidence_ref", "evidence_date")) {
            if (!colIdx.containsKey(req)) {
                throw new K1InputException("missing columns: required '" + req + "'");
            }
        }
        List<ChannelRow> rows = new ArrayList<>();
        for (int lineNo = 1; lineNo < lines.size(); lineNo++) {
            String raw = lines.get(lineNo);
            if (raw.isBlank()) {
                continue;
            }
            String[] cols = splitCsvLine(raw);
            String uid = getCol(cols, colIdx, "evse_uid");
            String ch = getCol(cols, colIdx, "channel");
            String status = getCol(cols, colIdx, "status");
            String hub = getCol(cols, colIdx, "hub");
            String ref = getCol(cols, colIdx, "evidence_ref");
            String dtStr = getCol(cols, colIdx, "evidence_date");

            if (uid.isEmpty()) {
                throw new K1InputException("line " + (lineNo + 1) + ": empty evse_uid");
            }
            if (!VALID_CHANNELS.contains(ch)) {
                throw new K1InputException("line " + (lineNo + 1) + ": unsupported channel '" + ch + "'");
            }
            if (!VALID_STATUSES.contains(status)) {
                throw new K1InputException("line " + (lineNo + 1) + ": invalid status '" + status + "'");
            }
            if ("HUB".equals(ch) && hub.isEmpty()) {
                throw new K1InputException("line " + (lineNo + 1) + ": HUB row needs hub");
            }
            if (!"HUB".equals(ch) && !hub.isEmpty()) {
                throw new K1InputException("line " + (lineNo + 1) + ": hub is only for HUB rows");
            }
            if (ref.isEmpty()) {
                throw new K1InputException("line " + (lineNo + 1) + ": missing evidence_ref");
            }
            rows.add(new ChannelRow(uid, ch, status, hub, ref, dtStr));
        }
        return rows;
    }

    /**
     * Evaluates K1 and K1-H corridor coverage gates from corridor index and channel rows.
     *
     * @param index corridor EVSE index
     * @param rows validated channel rows
     * @param asOf valuation date
     * @param k1hMinShare optional minimum Hubject share threshold (nullable)
     * @return immutable K1 report
     */
    public static K1Report buildReport(
        CorridorIndex index,
        List<ChannelRow> rows,
        LocalDate asOf,
        Double k1hMinShare
    ) {
        Map<String, IndexEntry> byUid = new LinkedHashMap<>();
        for (IndexEntry e : index.entries()) {
            byUid.put(e.evseUid(), e);
        }

        List<String> warnings = new ArrayList<>();
        if (!index.entries().isEmpty() && !"routed".equalsIgnoreCase(index.geometryQuality())) {
            warnings.add("geometry_quality=" + index.geometryQuality() + " is draft/approximate and not reliable");
        }

        Set<String> userListedConfirmed = new TreeSet<>();
        Set<String> unknownEvses = new TreeSet<>();
        Map<String, Integer> potential = new TreeMap<>();
        Map<String, Set<String>> channelEvses = new LinkedHashMap<>();
        for (String c : VALID_CHANNELS) {
            channelEvses.put(c, new LinkedHashSet<>());
        }
        Map<String, Set<String>> hubEvses = new TreeMap<>();
        Set<String> confirmedK1 = new LinkedHashSet<>();

        for (ChannelRow row : rows) {
            IndexEntry entry = byUid.get(row.evseUid());
            if (entry == null) {
                unknownEvses.add(row.evseUid());
                warnings.add("evse " + row.evseUid() + " is missing from the corridor index");
                continue;
            }
            if (!"confirmed".equals(row.status())) {
                String pk = row.channel() + "/" + row.status();
                potential.merge(pk, 1, Integer::sum);
                continue;
            }
            if (!entry.k1Evidence()) {
                userListedConfirmed.add(row.evseUid());
                continue;
            }
            confirmedK1.add(row.evseUid());
            channelEvses.get(row.channel()).add(row.evseUid());
            if ("HUB".equals(row.channel())) {
                hubEvses.computeIfAbsent(row.hub(), k -> new LinkedHashSet<>()).add(row.evseUid());
            }
        }

        int dcCount = 0;
        int dc150Plus = 0;
        Map<String, Integer> byPowerClass = new TreeMap<>();
        Map<String, Map<String, Integer>> byFamily = new TreeMap<>();
        for (String uid : confirmedK1) {
            IndexEntry e = byUid.get(uid);
            if ("DC".equalsIgnoreCase(e.powerType())) {
                dcCount++;
                if (e.maxPowerKw() >= 150.0) {
                    dc150Plus++;
                    byPowerClass.merge("DC>=150", 1, Integer::sum);
                } else {
                    byPowerClass.merge("DC<150", 1, Integer::sum);
                }
            } else if ("AC".equalsIgnoreCase(e.powerType())) {
                byPowerClass.merge("AC", 1, Integer::sum);
            } else {
                byPowerClass.merge("unknown", 1, Integer::sum);
            }
            for (String fam : e.families()) {
                byFamily.computeIfAbsent(fam, k -> new TreeMap<>()).merge("evse", 1, Integer::sum);
            }
        }

        Map<String, Integer> totals = new LinkedHashMap<>();
        totals.put("k1_evse", confirmedK1.size());
        totals.put("k1_dc_evse", dcCount);
        totals.put("k1_dc_150_plus_evse", dc150Plus);

        Map<String, Map<String, Integer>> byChannel = new LinkedHashMap<>();
        for (String c : VALID_CHANNELS) {
            byChannel.put(c, Map.of("evse", channelEvses.get(c).size()));
        }
        Map<String, Object> hubDetail = new TreeMap<>();
        for (Map.Entry<String, Set<String>> he : hubEvses.entrySet()) {
            hubDetail.put(he.getKey(), Map.of("evse", he.getValue().size()));
        }

        int hubjectCount = hubEvses.getOrDefault("HUBJECT", Set.of()).size();
        Double share = confirmedK1.isEmpty()
            ? null
            : BigDecimal.valueOf((double) hubjectCount / confirmedK1.size())
                .setScale(4, RoundingMode.HALF_UP).doubleValue();
        Boolean meetsProposal = share == null ? null : share >= 0.15;
        Boolean meetsThreshold = (k1hMinShare == null || share == null) ? null : share >= k1hMinShare;

        Map<String, Object> k1h = new LinkedHashMap<>();
        k1h.put("hubject_evse", hubjectCount);
        k1h.put("share_of_k1", share);
        k1h.put("meets_proposal", meetsProposal);
        k1h.put("meets_threshold", meetsThreshold);

        String k1Status = (confirmedK1.size() >= K1_TOTAL_MIN && dcCount >= K1_DC_MIN) ? "PASS" : "FAIL";
        String k1hStatus;
        if (k1hMinShare == null) {
            k1hStatus = "OPEN";
        } else if (meetsThreshold != null && meetsThreshold) {
            k1hStatus = "PASS";
        } else {
            k1hStatus = "FAIL";
        }

        Map<String, Map<String, Object>> gates = new LinkedHashMap<>();
        gates.put("K1", Map.of("status", k1Status, "as_of", asOf.toString()));
        gates.put("K1-H", Map.of("status", k1hStatus, "as_of", asOf.toString()));

        Map<String, List<String>> excluded = new LinkedHashMap<>();
        excluded.put("user_listed_with_confirmed_channel", new ArrayList<>(userListedConfirmed));
        excluded.put("channel_rows_for_unknown_evse", new ArrayList<>(unknownEvses));

        return new K1Report(
            totals, byChannel, hubDetail, byFamily, byPowerClass,
            potential, excluded, k1h, gates, warnings
        );
    }

    /**
     * Renders a concise Markdown K1 evidence summary.
     *
     * @param rep K1 report
     * @param asOf valuation date
     * @return formatted Markdown report
     */
    public static String renderMarkdown(K1Report rep, LocalDate asOf) {
        String k1Status = String.valueOf(rep.gates().get("K1").get("status"));
        String k1hStatus = String.valueOf(rep.gates().get("K1-H").get("status"));
        return "# K1 evidence count, " + asOf + "\n\n"
            + "- Gate status: K1 " + k1Status + " / K1-H " + k1hStatus + "\n"
            + "- Confirmed EVSEs: " + rep.totals().get("k1_evse")
            + " (DC: " + rep.totals().get("k1_dc_evse")
            + ", DC>=150kW: " + rep.totals().get("k1_dc_150_plus_evse") + ")\n";
    }

    /**
     * Converts {@link K1Report} to a nested map matching legacy JSON schema structure.
     *
     * @param rep K1 report
     * @return JSON-serializable map
     */
    public static Map<String, Object> toMap(K1Report rep) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totals", rep.totals());
        m.put("by_channel", rep.byChannel());
        m.put("hub_detail", rep.hubDetail());
        m.put("by_family", rep.byFamily());
        m.put("by_power_class", rep.byPowerClass());
        m.put("potential", rep.potential());
        m.put("excluded", rep.excluded());
        m.put("k1h", rep.k1h());
        m.put("gates", rep.gates());
        m.put("warnings", rep.warnings());
        return m;
    }

    private static String[] splitCsvLine(String line) {
        return line.split(",", -1);
    }

    private static String getCol(String[] cols, Map<String, Integer> idx, String name) {
        int i = idx.get(name);
        return i < cols.length ? cols[i].trim() : "";
    }
}
