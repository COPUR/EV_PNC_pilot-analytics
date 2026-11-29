import unittest

from pilot_analytics.privacy import (
    PrivacyViolationError,
    assert_no_pii,
    assert_pseudonymous_id,
    coarsen_coordinates_to_cell,
)


def _make_valid_tckn(prefix9: str = "123456789") -> str:
    digits = [int(c) for c in prefix9]
    d10 = ((sum(digits[0:9:2]) * 7) - sum(digits[1:8:2])) % 10
    d11 = (sum(digits) + d10) % 10
    return f"{prefix9}{d10}{d11}"


def _make_luhn_pan(prefix15: str = "411111111111111") -> str:
    digits = [int(c) for c in prefix15]
    total = 0
    for idx, d in enumerate(reversed(digits)):
        val = d * 2 if idx % 2 == 0 else d
        total += val - 9 if val > 9 else val
    check = (10 - (total % 10)) % 10
    return f"{prefix15}{check}"


class TestPrivacy(unittest.TestCase):
    def test_accepts_pseudonymous_ids(self):
        self.assertEqual(assert_pseudonymous_id("drv_9f8e7d6c5b"), "drv_9f8e7d6c5b")
        self.assertEqual(assert_pseudonymous_id("trip-2026-0001"), "trip-2026-0001")

    def test_rejects_direct_pii_identifiers(self):
        tckn = _make_valid_tckn()
        pan = _make_luhn_pan()
        bad_values = [
            ("email", "driver@example.com"),
            ("tckn", tckn),
            ("phone", "+905321234567"),
            ("phone_local", "05321234567"),
            ("vin", "1HGCM82633A004352"),
            ("iban", "TR330006100519786457841326"),
            ("pan", pan),
            ("empty", "   "),
        ]
        for label, val in bad_values:
            with self.subTest(label=label):
                with self.assertRaises(PrivacyViolationError):
                    assert_pseudonymous_id(val, field_name="driver_ref")

    def test_rejects_raw_gps_and_pii_fields_in_records(self):
        with self.assertRaises(PrivacyViolationError):
            assert_no_pii({"trip_id": "trip-1", "lat": 41.0151, "lon": 28.9795})
        with self.assertRaises(PrivacyViolationError):
            assert_no_pii({"trip_id": "trip-1", "nested": {"email": "a@b.com"}})
        assert_no_pii({"trip_id": "trip-1", "cell_id": coarsen_coordinates_to_cell(41.0151, 28.9795)})
