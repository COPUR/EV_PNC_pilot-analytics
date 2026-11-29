import unittest

from pilot_analytics.assignment import assign_cohort
from pilot_analytics.privacy import PrivacyViolationError


class TestAssignment(unittest.TestCase):
    def test_deterministic_hmac_assignment(self):
        key = "pilot-secret-key"
        first = assign_cohort("drv_abc123", key)
        second = assign_cohort("drv_abc123", key)
        self.assertEqual(first, second)
        self.assertIn(first, ("CONTROL", "TREATMENT"))

    def test_roughly_balanced_50_50_split(self):
        key = b"pilot-secret-key"
        cohorts = [assign_cohort(f"drv_{i:04d}", key) for i in range(400)]
        treatment = sum(1 for c in cohorts if c == "TREATMENT")
        self.assertGreater(treatment, 150)
        self.assertLess(treatment, 250)

    def test_rejects_pii_as_driver_ref(self):
        with self.assertRaises(PrivacyViolationError):
            assign_cohort("user@example.com", "secret")
