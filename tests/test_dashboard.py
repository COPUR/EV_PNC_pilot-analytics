import json
import tempfile
import unittest
from pathlib import Path

from pilot_analytics.dashboard import build_dashboard, export_dashboard
from pilot_analytics.kpis import compute_kpis
from pilot_analytics.price_sheet import TariffInput, evaluate_price_sheet


class TestDashboard(unittest.TestCase):
    def test_build_and_export_dashboard(self):
        k1_rep = {"gates": {"K1": {"status": "PASS"}, "K1-H": {"status": "PASS"}}}
        kpis = compute_kpis(
            sessions=[{"session_id": "s-1", "wait_minutes": 5.0, "period": "normal"}],
            trips=[{"trip_id": "t-1", "planned_minutes": 100.0, "actual_minutes": 105.0, "alternative_offered": True, "alternative_selected": True, "period": "peak"}],
            pnc_attempts=[{"driver_ref": "d-1", "success": True}],
            guest_offers=[{"session_id": "s-2", "completed_ad_hoc": True}],
            power_sharing_samples=[
                {"concurrent_vehicles": 1, "avg_power_kw": 160.0},
                {"concurrent_vehicles": 2, "avg_power_kw": 140.0},
            ],
            coverage_records=[{"k1_eligible": True, "live_within_15m": True}],
        )
        ps = evaluate_price_sheet([TariffInput("E1", "GUEST", 7.0, 0.0, 25.0, 0.10, 0.20, direct_card_price_tl_kwh=10.0)])
        dash = build_dashboard(as_of="2026-11-30", k1_report=k1_rep, kpis=kpis, price_sheet=ps)
        self.assertEqual(dash["verdict"], "GO")
        self.assertTrue(all(v["status"] == "PASS" for v in dash["kpi_statuses"].values()))

        with tempfile.TemporaryDirectory() as tmp:
            jp = Path(tmp) / "dash.json"
            mp = Path(tmp) / "dash.md"
            export_dashboard(dash, json_path=jp, md_path=mp)
            self.assertEqual(json.loads(jp.read_text())["verdict"], "GO")
            self.assertIn("# Corridor Pilot Dashboard (2026-11-30)", mp.read_text())
