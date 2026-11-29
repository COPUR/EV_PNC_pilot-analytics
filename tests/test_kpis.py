import unittest

from pilot_analytics.kpis import EvseCandidate, compute_kpis, deduplicate_evses
from pilot_analytics.privacy import PrivacyViolationError


class TestKPIsAndUnionFind(unittest.TestCase):
    def test_union_find_deduplication_is_order_independent(self):
        cands = [
            EvseCandidate("EPDK-1", "epdk_list", "ZES", "CELL8-10-20", "DC", 180.0),
            EvseCandidate("OCPI-1", "ocpi_feed", "zes", "CELL8-10-20", "DC", 180.0),
            EvseCandidate("HUB-1", "hub_feed", "ZES", "CELL8-10-20", "DC", 178.0),
            EvseCandidate("TRG-1", "ocpi_feed", "Trugo", "CELL8-10-20", "DC", 180.0),
        ]
        res1 = deduplicate_evses(cands)
        res2 = deduplicate_evses(list(reversed(cands)))
        self.assertEqual(res1, res2)
        self.assertEqual(res1, {"EPDK-1": ["EPDK-1", "HUB-1", "OCPI-1"], "TRG-1": ["TRG-1"]})

    def test_compute_kpis_1_to_7(self):
        rep = compute_kpis(
            sessions=[
                {"session_id": "ses-1", "wait_minutes": 4.0, "family": "M", "cluster": "Oksijen", "period": "normal", "cohort": "TREATMENT"},
                {"session_id": "ses-2", "wait_minutes": 8.0, "family": "M", "cluster": "Oksijen", "period": "peak", "cohort": "CONTROL"},
            ],
            trips=[
                {"trip_id": "trp-1", "planned_minutes": 100.0, "actual_minutes": 110.0, "alternative_offered": True, "alternative_selected": True, "period": "peak", "family": "M", "cohort": "TREATMENT"},
            ],
            pnc_attempts=[
                {"driver_ref": "drv-1", "success": True, "family": "M", "period": "normal", "cohort": "TREATMENT"},
                {"driver_ref": "drv-2", "success": False, "family": "M", "period": "normal", "cohort": "CONTROL"},
            ],
            guest_offers=[
                {"session_id": "ses-3", "completed_ad_hoc": True, "family": "A2", "period": "normal"},
                {"session_id": "ses-4", "completed_ad_hoc": False, "family": "A2", "period": "normal"},
            ],
            power_sharing_samples=[
                {"concurrent_vehicles": 1, "avg_power_kw": 160.0, "family": "M"},
                {"concurrent_vehicles": 2, "avg_power_kw": 120.0, "family": "M"},
            ],
            coverage_records=[
                {"k1_eligible": True, "live_within_15m": True, "family": "M"},
                {"k1_eligible": True, "live_within_15m": True, "family": "M"},
                {"k1_eligible": True, "live_within_15m": True, "family": "M"},
                {"k1_eligible": True, "live_within_15m": False, "family": "M"},
            ],
        )
        ov = rep["overall"]
        self.assertEqual(ov["KPI-1"], 6.0)
        self.assertEqual(ov["KPI-2"], 0.1)
        self.assertEqual(ov["KPI-3"], 0.5)
        self.assertEqual(ov["KPI-4"], 1.0)
        self.assertEqual(ov["KPI-5"], 0.5)
        self.assertEqual(ov["KPI-6"], 0.25)
        self.assertEqual(ov["KPI-7"], 0.75)
        self.assertEqual(rep["by_cohort"]["TREATMENT"]["KPI-1"], 4.0)
        self.assertEqual(rep["by_cohort"]["CONTROL"]["KPI-1"], 8.0)

    def test_kpi_job_rejects_raw_gps_or_pii(self):
        with self.assertRaises(PrivacyViolationError):
            compute_kpis(trips=[{"trip_id": "trp-1", "lat": 41.0, "lon": 29.0}])
