package com.evpnc.pilotanalytics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.evpnc.pilotanalytics.adapter.K1ReportService;
import com.evpnc.pilotanalytics.domain.K1CountEngine;
import com.evpnc.pilotanalytics.domain.K1CountEngine.ChannelRow;
import com.evpnc.pilotanalytics.domain.K1CountEngine.CorridorIndex;
import com.evpnc.pilotanalytics.domain.K1CountEngine.IndexEntry;
import com.evpnc.pilotanalytics.domain.K1CountEngine.K1InputException;
import com.evpnc.pilotanalytics.domain.K1CountEngine.K1Report;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class K1CountEngineTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 11, 3);

    private static IndexEntry entry(String uid, double kw, String ptype, List<String> fams, boolean k1Ok) {
        return new IndexEntry(uid, kw, ptype, fams, k1Ok, "ocpi_feed");
    }

    private static CorridorIndex index(String quality, IndexEntry... entries) {
        return new CorridorIndex("t", quality, List.of(entries));
    }

    private static ChannelRow row(String uid, String ch, String st, String hub) {
        return new ChannelRow(uid, ch, st, hub, "ref", "2026-11-01");
    }

    @Test
    void countsEachEvseOnceInTotalAndPerChannel() {
        K1Report rep = K1CountEngine.buildReport(
            index("routed", entry("A", 180, "DC", List.of("M"), true),
                entry("B", 120, "DC", List.of("M"), true)),
            List.of(
                row("A", "HUB", "confirmed", "HUBJECT"),
                row("A", "BILATERAL_OCPI", "confirmed", ""),
                row("A", "GUEST", "confirmed", ""),
                row("B", "GUEST", "confirmed", "")
            ),
            AS_OF, null
        );
        assertEquals(2, rep.totals().get("k1_evse"));
        assertEquals(1, rep.byChannel().get("HUB").get("evse"));
        assertEquals(1, rep.byChannel().get("BILATERAL_OCPI").get("evse"));
        assertEquals(2, rep.byChannel().get("GUEST").get("evse"));
    }

    @Test
    void dcAndFastDcAreSplit() {
        K1Report rep = K1CountEngine.buildReport(
            index("routed",
                entry("A", 180, "DC", List.of("M"), true),
                entry("B", 120, "DC", List.of("M"), true),
                entry("C", 22, "AC", List.of("M"), true),
                entry("D", 0, "", List.of("M"), true)),
            List.of(
                row("A", "BILATERAL_OCPI", "confirmed", ""),
                row("B", "BILATERAL_OCPI", "confirmed", ""),
                row("C", "BILATERAL_OCPI", "confirmed", ""),
                row("D", "BILATERAL_OCPI", "confirmed", "")
            ),
            AS_OF, null
        );
        assertEquals(2, rep.totals().get("k1_dc_evse"));
        assertEquals(1, rep.totals().get("k1_dc_150_plus_evse"));
        assertEquals(Map.of("AC", 1, "DC<150", 1, "DC>=150", 1, "unknown", 1), rep.byPowerClass());
    }

    @Test
    void offeredAndClaimedArePotentialNotEvidence() {
        K1Report rep = K1CountEngine.buildReport(
            index("routed", entry("A", 180, "DC", List.of("M"), true), entry("B", 180, "DC", List.of("M"), true)),
            List.of(row("A", "BILATERAL_OCPI", "offered", ""), row("B", "BILATERAL_OCPI", "claimed", "")),
            AS_OF, null
        );
        assertEquals(0, rep.totals().get("k1_evse"));
        assertEquals(Map.of("BILATERAL_OCPI/claimed", 1, "BILATERAL_OCPI/offered", 1), rep.potential());
    }

    @Test
    void userListedAndUnknownEvsesHandled() {
        K1Report uRep = K1CountEngine.buildReport(
            index("routed", entry("U", 180, "DC", List.of("M"), false)),
            List.of(row("U", "BILATERAL_OCPI", "confirmed", "")),
            AS_OF, null
        );
        assertEquals(0, uRep.totals().get("k1_evse"));
        assertEquals(List.of("U"), uRep.excluded().get("user_listed_with_confirmed_channel"));

        K1Report unkRep = K1CountEngine.buildReport(
            index("routed", entry("A", 180, "DC", List.of("M"), true)),
            List.of(row("A", "BILATERAL_OCPI", "confirmed", ""), row("ZZ", "BILATERAL_OCPI", "confirmed", "")),
            AS_OF, null
        );
        assertEquals(List.of("ZZ"), unkRep.excluded().get("channel_rows_for_unknown_evse"));
        assertTrue(unkRep.warnings().stream().anyMatch(w -> w.contains("missing from the corridor index")));
    }

    @Test
    void k1GateNeeds120EvseAnd45DcAndK1hThreshold() {
        assertEquals("PASS", runK1Status(45, 75));
        assertEquals("FAIL", runK1Status(44, 76));
        assertEquals("FAIL", runK1Status(45, 74));

        K1Report openRep = K1CountEngine.buildReport(
            index("routed",
                entry("E0", 180, "DC", List.of("M"), true),
                entry("E1", 180, "DC", List.of("M"), true),
                entry("E2", 180, "DC", List.of("M"), true),
                entry("E3", 180, "DC", List.of("M"), true),
                entry("E4", 180, "DC", List.of("M"), true)),
            List.of(
                row("E0", "HUB", "confirmed", "HUBJECT"),
                row("E1", "BILATERAL_OCPI", "confirmed", ""),
                row("E2", "BILATERAL_OCPI", "confirmed", ""),
                row("E3", "BILATERAL_OCPI", "confirmed", ""),
                row("E4", "BILATERAL_OCPI", "confirmed", "")
            ),
            AS_OF, null
        );
        assertEquals(0.2, openRep.k1h().get("share_of_k1"));
        assertEquals(true, openRep.k1h().get("meets_proposal"));
        assertNull(openRep.k1h().get("meets_threshold"));
        assertEquals("OPEN", openRep.gates().get("K1-H").get("status"));
    }

    private String runK1Status(int nDc, int nAc) {
        List<IndexEntry> ents = new ArrayList<>();
        List<ChannelRow> rows = new ArrayList<>();
        for (int i = 0; i < nDc; i++) {
            String id = "D" + i;
            ents.add(entry(id, 180, "DC", List.of("M"), true));
            rows.add(row(id, "BILATERAL_OCPI", "confirmed", ""));
        }
        for (int i = 0; i < nAc; i++) {
            String id = "A" + i;
            ents.add(entry(id, 22, "AC", List.of("M"), true));
            rows.add(row(id, "BILATERAL_OCPI", "confirmed", ""));
        }
        return String.valueOf(K1CountEngine.buildReport(
            new CorridorIndex("t", "routed", ents), rows, AS_OF, null).gates().get("K1").get("status"));
    }

    @Test
    void cliEndToEndOnSamplesAndRejectsBadCsv(@TempDir Path tmp) throws IOException {
        Path root = Path.of(System.getProperty("pilot.root", ".")).toAbsolutePath().normalize();
        Path jOut = tmp.resolve("r.json");
        Path mOut = tmp.resolve("r.md");
        int rc = K1ReportService.runCli(new String[]{
            "--index", root.resolve("evidence/samples/index-sample.json").toString(),
            "--channels", root.resolve("evidence/samples/channels-sample.csv").toString(),
            "--as-of", "2026-11-03",
            "--json-out", jOut.toString(),
            "--md-out", mOut.toString()
        }, System.err);
        assertEquals(0, rc);
        JsonNode d = JsonMapper.builder().build().readTree(Files.readString(jOut));
        assertEquals(2, d.path("totals").path("k1_evse").asInt());
        assertEquals(2, d.path("totals").path("k1_dc_evse").asInt());
        assertEquals(1, d.path("totals").path("k1_dc_150_plus_evse").asInt());
        assertEquals("SAMPLE-4", d.path("excluded").path("user_listed_with_confirmed_channel").get(0).asString());
        assertEquals("SAMPLE-9", d.path("excluded").path("channel_rows_for_unknown_evse").get(0).asString());
        String md = Files.readString(mOut);
        assertTrue(md.startsWith("# K1 evidence count, 2026-11-03"));

        Path badCsv = tmp.resolve("bad.csv");
        Files.writeString(badCsv, "evse_uid,channel,status,hub,evidence_ref,evidence_date\nA,NOPE,confirmed,,r,d\n");
        assertThrows(K1InputException.class, () -> K1CountEngine.readChannels(badCsv));
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int badRc = K1ReportService.runCli(new String[]{
            "--index", root.resolve("evidence/samples/index-sample.json").toString(),
            "--channels", badCsv.toString()
        }, new PrintStream(errBuf));
        assertEquals(2, badRc);
        assertTrue(errBuf.toString().contains("channel"));
    }

    @Test
    void validatesK1hThresholdPassFailAndDraftGeometryWarning() {
        CorridorIndex draftIdx = index("draft-waypoints",
            entry("E0", 180, "DC", List.of("M"), true),
            entry("E1", 180, "DC", List.of("M"), true)
        );
        List<ChannelRow> rows = List.of(
            row("E0", "HUB", "confirmed", "HUBJECT"),
            row("E1", "BILATERAL_OCPI", "confirmed", "")
        );
        K1Report passK1h = K1CountEngine.buildReport(draftIdx, rows, AS_OF, 0.20);
        assertEquals("PASS", passK1h.gates().get("K1-H").get("status"));
        assertEquals(true, passK1h.k1h().get("meets_threshold"));
        assertTrue(passK1h.warnings().stream().anyMatch(w -> w.contains("draft/approximate")));
        assertEquals(passK1h.totals(), K1CountEngine.toMap(passK1h).get("totals"));

        K1Report failK1h = K1CountEngine.buildReport(draftIdx, rows, AS_OF, 0.75);
        assertEquals("FAIL", failK1h.gates().get("K1-H").get("status"));
        assertEquals(false, failK1h.k1h().get("meets_threshold"));

        K1Report emptyConfirmed = K1CountEngine.buildReport(index("routed"), List.of(), AS_OF, 0.20);
        assertNull(emptyConfirmed.k1h().get("share_of_k1"));
        assertEquals("FAIL", emptyConfirmed.gates().get("K1-H").get("status"));
    }

    @Test
    void readChannelsRejectsMalformedCsvsAndSkipsBlankLines(@TempDir Path tmp) throws IOException {
        assertThrows(K1InputException.class, () -> K1CountEngine.readChannels(tmp.resolve("missing.csv")));

        Path emptyCsv = tmp.resolve("empty.csv");
        Files.writeString(emptyCsv, "");
        assertThrows(K1InputException.class, () -> K1CountEngine.readChannels(emptyCsv));

        Path missingCol = tmp.resolve("missing-col.csv");
        Files.writeString(missingCol, "evse_uid,channel\nA,GUEST\n");
        assertThrows(K1InputException.class, () -> K1CountEngine.readChannels(missingCol));

        List<String> invalidRows = List.of(
            ",GUEST,confirmed,,ref,2026-11-01",
            "A,GUEST,bogus,,ref,2026-11-01",
            "A,HUB,confirmed,,ref,2026-11-01",
            "A,GUEST,confirmed,HUBJECT,ref,2026-11-01",
            "A,GUEST,confirmed,,,2026-11-01"
        );
        String header = "evse_uid,channel,status,hub,evidence_ref,evidence_date\n";
        for (int i = 0; i < invalidRows.size(); i++) {
            Path p = tmp.resolve("bad-" + i + ".csv");
            Files.writeString(p, header + invalidRows.get(i) + "\n");
            assertThrows(K1InputException.class, () -> K1CountEngine.readChannels(p));
        }

        Path withBlank = tmp.resolve("blank.csv");
        Files.writeString(withBlank,
            "evse_uid,channel,status,hub,evidence_ref,evidence_date\n\nA,GUEST,confirmed,,ref,2026-11-01\n   \n");
        assertEquals(1, K1CountEngine.readChannels(withBlank).size());
    }

    @Test
    void cliHelperChecksInvocationFlagsMissingArgsAndMissingIndex(@TempDir Path tmp) {
        assertTrue(K1ReportService.isCliInvocation(new String[]{"--k1-cli"}));
        assertTrue(K1ReportService.isCliInvocation(new String[]{"--index", "idx.json"}));
        assertFalse(K1ReportService.isCliInvocation(new String[]{"--server.port=8080"}));

        assertThrows(K1InputException.class, () -> K1ReportService.readIndex(tmp.resolve("missing.json")));

        ByteArrayOutputStream usageErr = new ByteArrayOutputStream();
        int missingArgsRc = K1ReportService.runCli(new String[]{"--k1-cli"}, new PrintStream(usageErr));
        assertEquals(2, missingArgsRc);
        assertTrue(usageErr.toString().contains("usage:"));

        Path root = Path.of(System.getProperty("pilot.root", ".")).toAbsolutePath().normalize();
        int k1hRc = K1ReportService.runCli(new String[]{
            "--index", root.resolve("evidence/samples/index-sample.json").toString(),
            "--channels", root.resolve("evidence/samples/channels-sample.csv").toString(),
            "--k1h-min-share", "0.20"
        }, System.err);
        assertEquals(0, k1hRc);
    }
}
