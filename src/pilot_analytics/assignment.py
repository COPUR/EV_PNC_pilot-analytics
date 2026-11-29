"""Deterministic cohort assignment (CONTROL / TREATMENT) via HMAC-SHA256 (CP-KPI-002).

Drivers are enrolled using only their pseudonymous `driver_ref` and assigned
deterministically so baseline vs. route-optimization KPI comparisons are
reproducible without storing raw assignment tables on analytics events.
"""

from __future__ import annotations

import hashlib
import hmac
from typing import Literal

from pilot_analytics.privacy import assert_pseudonymous_id

Cohort = Literal["CONTROL", "TREATMENT"]

DEFAULT_TREATMENT_RATIO = 0.50


def assign_cohort(
    driver_ref: str,
    secret_key: str | bytes,
    *,
    experiment: str = "corridor-pilot-v1",
    treatment_ratio: float = DEFAULT_TREATMENT_RATIO,
) -> Cohort:
    """Deterministically assign a pseudonymous driver_ref to CONTROL or TREATMENT."""
    clean_ref = assert_pseudonymous_id(driver_ref, field_name="driver_ref")
    if not (0.0 <= treatment_ratio <= 1.0):
        raise ValueError("treatment_ratio must be between 0.0 and 1.0")
    key_bytes = secret_key.encode("utf-8") if isinstance(secret_key, str) else bytes(secret_key)
    if not key_bytes:
        raise ValueError("secret_key must not be empty")

    msg = f"{experiment}:{clean_ref}".encode("utf-8")
    digest = hmac.new(key_bytes, msg, hashlib.sha256).digest()
    bucket = int.from_bytes(digest[:8], "big") / float(1 << 64)
    return "TREATMENT" if bucket < treatment_ratio else "CONTROL"
