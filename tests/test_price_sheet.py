import unittest

from pilot_analytics.price_sheet import PricingPolicyError, TariffInput, compute_guest_price, evaluate_price_sheet


class TestPriceSheet(unittest.TestCase):
    def test_adr_0006_guest_price_formula(self):
        t = TariffInput(
            evse_uid="TR*ZES*E1",
            channel="HUB",
            b2b_energy_tl_kwh=6.0,
            non_energy_components_tl=25.0,
            reference_session_kwh=25.0,
            margin=0.12,
            vat=0.20,
            direct_card_price_tl_kwh=9.50,
        )
        # (6.0 + 1.0) * 1.12 * 1.20 = 9.408
        self.assertEqual(compute_guest_price(t), 9.408)

    def test_rejects_margin_above_20_percent(self):
        t = TariffInput("E1", "GUEST", 6.0, 0.0, 25.0, margin=0.22, vat=0.20)
        with self.assertRaises(PricingPolicyError):
            compute_guest_price(t)

    def test_flags_evse_exceeding_15_percent_direct_card_band(self):
        report = evaluate_price_sheet(
            [
                TariffInput("E1", "GUEST", 7.38, 0.0, 25.0, margin=0.15, vat=0.20, direct_card_price_tl_kwh=10.0),
                TariffInput("E2", "GUEST", 8.80, 0.0, 25.0, margin=0.12, vat=0.20, direct_card_price_tl_kwh=10.0),
            ]
        )
        # E1: 7.38*1.15*1.20 = 10.1844 (1.84% over 10.0)
        # E2: 8.80*1.12*1.20 = 11.8272 (18.27% over 10.0 -> flagged)
        self.assertEqual(report["flagged_evses"], ["E2"])
        self.assertEqual(report["flagged_count"], 1)
        self.assertTrue(report["passes_k8_average"])
