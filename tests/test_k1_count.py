import contextlib
import datetime as dt
import io
import json
import tempfile
import unittest
from pathlib import Path

from pilot_analytics.evidence import k1_count as k1

AS_OF = dt.date(2026, 11, 3)


def entry(uid, kw=180, ptype="DC", families=("M",), k1_ok=True):
    return {
        "evse_uid": uid,
        "max_power_kw": kw,
        "power_type": ptype,
        "families": list(families),
        "k1_evidence": k1_ok,
        "source": "ocpi_feed",
    }


def index(*entries, quality="routed"):
    return {"geometry_version": "t", "geometry_quality": quality, "entries": list(entries)}


def row(uid, channel="BILATERAL_OCPI", status="confirmed", hub=""):
    return k1.ChannelRow(uid, channel, status, hub, "ref", "2026-11-01")


class TestK1Count(unittest.TestCase):
    def test_counts_each_evse_once_in_total_and_once_per_channel(self):
        rep = k1.build_report(
            index(entry("A"), entry("B", kw=120)),
            [row("A", "HUB", hub="HUBJECT"), row("A"), row("A", "GUEST"), row("B", "GUEST")],
            AS_OF,
        )
        self.assertEqual(rep.totals["k1_evse"], 2)
        self.assertEqual(rep.by_channel["HUB"]["evse"], 1)
        self.assertEqual(rep.by_channel["BILATERAL_OCPI"]["evse"], 1)
        self.assertEqual(rep.by_channel["GUEST"]["evse"], 2)
        self.assertEqual(rep.by_channel["HUB_detail"]["HUBJECT"]["evse"], 1)

    def test_dc_and_fast_dc_are_split(self):
        rep = k1.build_report(
            index(entry("A", 180), entry("B", 120), entry("C", 22, "AC"), entry("D", 0, "")),
            [row(u) for u in "ABCD"],
            AS_OF,
        )
        self.assertEqual((rep.totals["k1_dc_evse"], rep.totals["k1_dc_150_plus_evse"]), (2, 1))
        self.assertEqual(rep.by_power_class, {"AC": 1, "DC<150": 1, "DC>=150": 1, "unknown": 1})

    def test_offered_and_claimed_are_potential_not_evidence(self):
        rep = k1.build_report(
            index(entry("A"), entry("B")),
            [row("A", status="offered"), row("B", status="claimed")],
            AS_OF,
        )
        self.assertEqual(rep.totals["k1_evse"], 0)
        self.assertEqual(rep.potential, {"BILATERAL_OCPI/claimed": 1, "BILATERAL_OCPI/offered": 1})

    def test_user_listed_station_never_counts_even_with_a_confirmed_row(self):
        rep = k1.build_report(index(entry("U", k1_ok=False)), [row("U")], AS_OF)
        self.assertEqual(rep.totals["k1_evse"], 0)
        self.assertEqual(rep.excluded["user_listed_with_confirmed_channel"], ["U"])

    def test_rows_for_unknown_evses_are_reported(self):
        rep = k1.build_report(index(entry("A")), [row("A"), row("ZZ")], AS_OF)
        self.assertEqual(rep.excluded["channel_rows_for_unknown_evse"], ["ZZ"])
        self.assertTrue(any("missing from the corridor index" in w for w in rep.warnings))

    def test_k1_gate_needs_120_evse_and_45_dc(self):
        def run(n_dc, n_ac):
            ents = [entry(f"D{i}") for i in range(n_dc)] + [entry(f"A{i}", 22, "AC") for i in range(n_ac)]
            return k1.build_report(index(*ents), [row(e["evse_uid"]) for e in ents], AS_OF).gates["K1"]["status"]

        self.assertEqual(run(45, 75), "PASS")
        self.assertEqual(run(44, 76), "FAIL")
        self.assertEqual(run(45, 74), "FAIL")

    def test_k1h_share_and_open_threshold(self):
        rep = k1.build_report(
            index(*[entry(f"E{i}") for i in range(5)]),
            [row("E0", "HUB", hub="HUBJECT")] + [row(f"E{i}") for i in range(1, 5)],
            AS_OF,
        )
        self.assertEqual(rep.k1h["share_of_k1"], 0.2)
        self.assertIs(rep.k1h["meets_proposal"], True)
        self.assertIsNone(rep.k1h["meets_threshold"])
        self.assertEqual(rep.gates["K1-H"]["status"], "OPEN")
        set_ = k1.build_report(index(entry("E0")), [row("E0", "HUB", hub="HUBJECT")], AS_OF, k1h_min_share=0.5)
        self.assertEqual(set_.gates["K1-H"]["status"], "PASS")
        low = k1.build_report(
            index(entry("E0"), entry("E1")),
            [row("E0", "HUB", hub="HUBJECT"), row("E1")],
            AS_OF,
            k1h_min_share=0.6,
        )
        self.assertEqual(low.gates["K1-H"]["status"], "FAIL")

    def test_hub_other_than_hubject_does_not_feed_k1h(self):
        rep = k1.build_report(index(entry("A")), [row("A", "HUB", hub="GIREVE")], AS_OF)
        self.assertEqual(rep.k1h["hubject_evse"], 0)
        self.assertEqual(rep.by_channel["HUB"]["evse"], 1)

    def test_empty_inputs_do_not_divide_by_zero(self):
        rep = k1.build_report(index(), [], AS_OF)
        self.assertIsNone(rep.k1h["share_of_k1"])
        self.assertEqual(rep.gates["K1"]["status"], "FAIL")

    def test_draft_geometry_warns(self):
        rep = k1.build_report(index(entry("A"), quality="draft-waypoints"), [row("A")], AS_OF)
        self.assertTrue(any("not reliable" in w for w in rep.warnings))
        self.assertFalse(k1.build_report(index(entry("A")), [row("A")], AS_OF).warnings)

    def test_a_station_near_two_families_counts_in_both(self):
        rep = k1.build_report(index(entry("A", families=("M", "A2"))), [row("A")], AS_OF)
        self.assertEqual(rep.by_family["M"]["evse"], 1)
        self.assertEqual(rep.by_family["A2"]["evse"], 1)
        self.assertEqual(rep.totals["k1_evse"], 1)

    def test_bad_channel_rows_are_rejected(self):
        cases = [
            ("A,SMOKE,confirmed,,r,d", "channel"),
            ("A,GUEST,maybe,,r,d", "status"),
            ("A,HUB,confirmed,,r,d", "needs hub"),
            ("A,GUEST,confirmed,HUBJECT,r,d", "only for HUB"),
            ("A,GUEST,confirmed,,,d", "evidence_ref"),
            (",GUEST,confirmed,,r,d", "empty evse_uid"),
        ]
        with tempfile.TemporaryDirectory() as tmp:
            for idx, (line, msg) in enumerate(cases):
                with self.subTest(line=line):
                    p = Path(tmp) / f"c_{idx}.csv"
                    p.write_text("evse_uid,channel,status,hub,evidence_ref,evidence_date\n" + line + "\n")
                    with self.assertRaisesRegex(k1.InputError, msg):
                        k1.read_channels(p)

    def test_missing_columns_are_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp) / "c.csv"
            p.write_text("evse_uid,channel\nA,GUEST\n")
            with self.assertRaisesRegex(k1.InputError, "missing columns"):
                k1.read_channels(p)

    def test_cli_end_to_end_on_the_sample_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            j, m = Path(tmp) / "r.json", Path(tmp) / "r.md"
            rc = k1.main(
                [
                    "--index",
                    "evidence/samples/index-sample.json",
                    "--channels",
                    "evidence/samples/channels-sample.csv",
                    "--as-of",
                    "2026-11-03",
                    "--json-out",
                    str(j),
                    "--md-out",
                    str(m),
                ]
            )
            self.assertEqual(rc, 0)
            d = json.loads(j.read_text())
            self.assertEqual(d["totals"]["k1_evse"], 2)
            self.assertEqual(d["totals"]["k1_dc_evse"], 2)
            self.assertEqual(d["totals"]["k1_dc_150_plus_evse"], 1)
            self.assertEqual(d["excluded"]["user_listed_with_confirmed_channel"], ["SAMPLE-4"])
            self.assertEqual(d["excluded"]["channel_rows_for_unknown_evse"], ["SAMPLE-9"])
            self.assertEqual(d["potential"], {"BILATERAL_OCPI/offered": 1})
            text = m.read_text()
            self.assertTrue(text.startswith("# K1 evidence count, 2026-11-03"))
            self.assertIn("K1 FAIL", text.splitlines()[2])

    def test_cli_reports_bad_input_with_exit_code_2(self):
        with tempfile.TemporaryDirectory() as tmp:
            bad = Path(tmp) / "c.csv"
            bad.write_text("evse_uid,channel,status\nA,NOPE,confirmed\n")
            err = io.StringIO()
            with contextlib.redirect_stderr(err):
                rc = k1.main(["--index", "evidence/samples/index-sample.json", "--channels", str(bad)])
            self.assertEqual(rc, 2)
            self.assertIn("channel", err.getvalue())
