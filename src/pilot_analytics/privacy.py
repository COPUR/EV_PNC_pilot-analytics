"""Privacy guardrails for pilot analytics (CP-KPI-004, ADR-0013).

All analytics inputs must carry pseudonymous references (driverRef, tripId,
vehicleRef) and H3/cell-coarsened locations after retention. Direct personal
identifiers (email, TCKN, phone, VIN, IBAN, payment card PAN, raw GPS fields)
are rejected before entering batch KPI jobs or cohort assignment.
"""

from __future__ import annotations

import math
import re
from collections.abc import Mapping
from typing import Any

EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")
# Turkish IBAN (TR + 24 digits) or generic IBAN (2 letters + 2 digits + 11..30 alnum)
IBAN_RE = re.compile(r"\b(?:TR\d{24}|[A-Z]{2}\d{2}[A-Z0-9]{11,30})\b", re.IGNORECASE)
# ISO 3779 VIN: 17 chars excluding I, O, Q, containing at least one digit and one letter
VIN_RE = re.compile(r"\b(?=[A-HJ-NPR-Z0-9]{17}\b)(?=.*\d)(?=.*[A-HJ-NPR-Z])[A-HJ-NPR-Z0-9]{17}\b")
# Phone patterns: +90..., 0090..., 05xx..., or E.164 +<7..15 digits>
PHONE_RE = re.compile(r"(?:\+\d{1,3}[\s.-]?(?:\(?\d{2,4}\)?[\s.-]?){2,4}\d{2,4}|\b0?5\d{2}[\s.-]?\d{3}[\s.-]?\d{2}[\s.-]?\d{2}\b)")
# Pseudonymous ID allowed format
PSEUDO_ID_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9:_-]{2,127}$")

RAW_GPS_KEYS = frozenset(
    {
        "lat",
        "lon",
        "lng",
        "latitude",
        "longitude",
        "gps",
        "raw_lat",
        "raw_lon",
        "raw_gps",
        "coords",
        "coordinates",
    }
)

PII_FIELD_NAMES = frozenset(
    {
        "email",
        "e_mail",
        "tckn",
        "vkn",
        "national_id",
        "phone",
        "msisdn",
        "vin",
        "plate",
        "license_plate",
        "iban",
        "pan",
        "card_number",
        "full_name",
        "address",
    }
)


class PrivacyViolationError(ValueError):
    """Raised when direct personal data or raw GPS is detected in analytics inputs."""


def is_valid_tckn(digits: str) -> bool:
    """Validate an 11-digit Turkish Republic Identity Number (TCKN) checksum."""
    if len(digits) != 11 or not digits.isdigit() or digits[0] == "0":
        return False
    nums = [int(c) for c in digits]
    odd_sum = sum(nums[0:9:2])
    even_sum = sum(nums[1:8:2])
    d10 = ((odd_sum * 7) - even_sum) % 10
    d11 = sum(nums[:10]) % 10
    return nums[9] == d10 and nums[10] == d11


def is_valid_luhn_pan(value: str) -> bool:
    """Return True if value (stripping spaces/dashes) is a 13..19 digit Luhn-valid PAN."""
    digits = re.sub(r"[\s-]+", "", value)
    if not (13 <= len(digits) <= 19) or not digits.isdigit():
        return False
    total = 0
    for idx, ch in enumerate(reversed(digits)):
        d = int(ch)
        if idx % 2 == 1:
            d *= 2
            if d > 9:
                d -= 9
        total += d
    return total % 10 == 0


def detect_pii_in_text(value: str) -> str | None:
    """Return the detected PII category if value contains direct PII, else None."""
    text = value.strip()
    if not text:
        return None
    if EMAIL_RE.search(text):
        return "email"
    for candidate in re.findall(r"\b\d{11}\b", text):
        if is_valid_tckn(candidate):
            return "tckn"
    if IBAN_RE.search(text.replace(" ", "")):
        return "iban"
    if is_valid_luhn_pan(text):
        return "pan"
    for candidate in re.findall(r"(?:\d[\s-]?){13,19}", text):
        if is_valid_luhn_pan(candidate):
            return "pan"
    if PHONE_RE.search(text):
        return "phone"
    if VIN_RE.search(text.upper()):
        return "vin"
    return None


def assert_pseudonymous_id(value: str, *, field_name: str = "id") -> str:
    """Validate that value is a non-empty pseudonymous identifier with no PII."""
    if not isinstance(value, str):
        raise PrivacyViolationError(f"{field_name} must be a string")
    cleaned = value.strip()
    if not cleaned:
        raise PrivacyViolationError(f"{field_name} must not be empty")
    kind = detect_pii_in_text(cleaned)
    if kind is not None:
        raise PrivacyViolationError(f"{field_name} rejected: contains direct PII ({kind})")
    if not PSEUDO_ID_RE.match(cleaned):
        raise PrivacyViolationError(f"{field_name} rejected: invalid pseudonymous ID format")
    return cleaned


def assert_no_pii(record: Mapping[str, Any], *, path: str = "record") -> None:
    """Recursively verify a mapping contains no direct PII fields, values, or raw GPS."""
    for key, val in record.items():
        k_lower = str(key).strip().lower()
        loc = f"{path}.{key}"
        if k_lower in RAW_GPS_KEYS and val is not None:
            raise PrivacyViolationError(f"{loc} rejected: raw GPS coordinates are forbidden in analytics")
        if k_lower in PII_FIELD_NAMES and val not in (None, ""):
            raise PrivacyViolationError(f"{loc} rejected: PII field {k_lower!r} is forbidden")
        if isinstance(val, str):
            kind = detect_pii_in_text(val)
            if kind is not None:
                raise PrivacyViolationError(f"{loc} rejected: contains direct PII ({kind})")
        elif isinstance(val, Mapping):
            assert_no_pii(val, path=loc)
        elif isinstance(val, (list, tuple)):
            for idx, item in enumerate(val):
                if isinstance(item, Mapping):
                    assert_no_pii(item, path=f"{loc}[{idx}]")
                elif isinstance(item, str):
                    kind = detect_pii_in_text(item)
                    if kind is not None:
                        raise PrivacyViolationError(f"{loc}[{idx}] rejected: contains direct PII ({kind})")


def coarsen_coordinates_to_cell(lat: float, lon: float, precision_deg: float = 0.005) -> str:
    """Coarsen WGS84 coordinates into a deterministic ~500 m spatial cell ID (CP-KPI-004).

    Provides an offline stdlib spatial cell approximation (~H3 resolution 8 scale)
    when dropping raw GPS traces after the 90-day retention boundary.
    """
    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
        raise ValueError("coordinates out of WGS84 range")
    if precision_deg <= 0:
        raise ValueError("precision_deg must be positive")
    q_lat = math.floor((lat + 90.0) / precision_deg)
    q_lon = math.floor((lon + 180.0) / precision_deg)
    return f"CELL8-{q_lat:05d}-{q_lon:05d}"
