"""Guest price calculation (ADR-0006) and direct card price sheet audit (CP-PRICE-001..003)."""

from __future__ import annotations

import csv
from dataclasses import dataclass
from pathlib import Path

MAX_MARGIN = 0.20  # CP-PRICE-002 cap until TR-06 confirms tier rule
MAX_CARD_PREMIUM = 0.15  # CP-PRICE-002 flag threshold above CPO direct card price


class PricingPolicyError(ValueError):
    """Raised when pricing configuration violates ADR-0006 or CP-PRICE-002."""


@dataclass(frozen=True)
class TariffInput:
    evse_uid: str
    channel: str
    b2b_energy_tl_kwh: float
    non_energy_components_tl: float
    reference_session_kwh: float
    margin: float
    vat: float
    direct_card_price_tl_kwh: float | None = None
    currency: str = "TRY"
    fx_rate_tl_per_unit: float = 1.0


@dataclass(frozen=True)
class EvaluatedPrice:
    evse_uid: str
    channel: str
    guest_price_tl_kwh: float
    direct_card_price_tl_kwh: float | None
    premium_ratio: float | None
    exceeds_15pct_band: bool


def compute_guest_price(tariff: TariffInput) -> float:
    """Compute guest TL/kWh price using ADR-0006 formula and enforce CP-PRICE-002 margin cap."""
    if tariff.margin < 0 or tariff.margin > MAX_MARGIN:
        raise PricingPolicyError(
            f"margin {tariff.margin:.4f} exceeds cap {MAX_MARGIN:.2f} (CP-PRICE-002)"
        )
    if tariff.vat < 0:
        raise PricingPolicyError("vat must be non-negative")
    if tariff.reference_session_kwh <= 0:
        raise PricingPolicyError("reference_session_kwh must be positive")
    if tariff.b2b_energy_tl_kwh < 0 or tariff.non_energy_components_tl < 0:
        raise PricingPolicyError("B2B cost components must be non-negative")
    if tariff.fx_rate_tl_per_unit <= 0:
        raise PricingPolicyError("fx_rate_tl_per_unit must be positive")

    energy_tl = tariff.b2b_energy_tl_kwh * tariff.fx_rate_tl_per_unit
    non_energy_tl = tariff.non_energy_components_tl * tariff.fx_rate_tl_per_unit
    base_tl_kwh = energy_tl + (non_energy_tl / tariff.reference_session_kwh)
    guest = base_tl_kwh * (1.0 + tariff.margin) * (1.0 + tariff.vat)
    return round(guest, 4)


def evaluate_price_sheet(tariffs: list[TariffInput]) -> dict:
    """Evaluate guest prices across EVSEs and flag >15% excess over direct card price."""
    items: list[EvaluatedPrice] = []
    flagged: list[str] = []
    premiums: list[float] = []

    for t in sorted(tariffs, key=lambda x: (x.evse_uid, x.channel)):
        guest = compute_guest_price(t)
        premium: float | None = None
        exceeds = False
        if t.direct_card_price_tl_kwh is not None and t.direct_card_price_tl_kwh > 0:
            premium = round((guest - t.direct_card_price_tl_kwh) / t.direct_card_price_tl_kwh, 4)
            premiums.append(premium)
            exceeds = premium > MAX_CARD_PREMIUM + 1e-9
            if exceeds:
                flagged.append(t.evse_uid)
        items.append(
            EvaluatedPrice(
                evse_uid=t.evse_uid,
                channel=t.channel,
                guest_price_tl_kwh=guest,
                direct_card_price_tl_kwh=t.direct_card_price_tl_kwh,
                premium_ratio=premium,
                exceeds_15pct_band=exceeds,
            )
        )

    avg_premium = round(sum(premiums) / len(premiums), 4) if premiums else None
    return {
        "total_evaluated": len(items),
        "flagged_count": len(flagged),
        "flagged_evses": flagged,
        "average_premium_ratio": avg_premium,
        "passes_k8_average": (avg_premium <= MAX_CARD_PREMIUM) if avg_premium is not None else None,
        "items": [
            {
                "evse_uid": it.evse_uid,
                "channel": it.channel,
                "guest_price_tl_kwh": it.guest_price_tl_kwh,
                "direct_card_price_tl_kwh": it.direct_card_price_tl_kwh,
                "premium_ratio": it.premium_ratio,
                "exceeds_15pct_band": it.exceeds_15pct_band,
            }
            for it in items
        ],
    }


def read_direct_card_sheet(path: Path) -> dict[str, float]:
    """Read weekly direct card price sheet CSV (evse_uid, direct_card_price_tl_kwh)."""
    prices: dict[str, float] = {}
    with path.open(newline="", encoding="utf-8") as fh:
        reader = csv.DictReader(fh)
        missing = {"evse_uid", "direct_card_price_tl_kwh"} - set(reader.fieldnames or [])
        if missing:
            raise ValueError(f"{path}: missing columns {sorted(missing)}")
        for row in reader:
            uid = (row.get("evse_uid") or "").strip()
            if not uid:
                raise ValueError(f"{path}: empty evse_uid")
            prices[uid] = float(row["direct_card_price_tl_kwh"])
    return prices
