# EV_PNC_pilot-analytics — Active TODO Checklist

- [x] Consolidate `C-03` (`k1_count`), `CLAUDE.md`, and `.github/CODEOWNERS` onto `main`.
- [x] Implement `privacy.py`, `assignment.py`, `price_sheet.py`, `kpis.py`, and `dashboard.py` using Python stdlib only.
- [x] Convert tests to stdlib `unittest` and verify `PYTHONPATH=src PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tests -v`.
- [x] Update SHA-pinned `test.yml`, `auditor.yml` (`review / verdict`), `review.yml`, and `.gitignore` guardrails.
- [ ] Wire scheduled daily batch runner against TimescaleDB / Kafka compacted snapshots in `EV_PNC_infra`.
