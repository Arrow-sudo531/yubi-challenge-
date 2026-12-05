# Input data and schema

All sample files here are **illustrative**: the instruments are not real securities, the market data
and demand data are **SYNTHETIC**, and the holiday calendar is a simplified sample.

| File | Role | Read by |
|---|---|---|
| `bonds.csv` | term sheets + quotes (CSV) | `run --data data`, `price --bonds` |
| `bonds_sample.json` | the same schema in JSON (3 records, one with a misspelt field) | `price --bonds data/bonds_sample.json` |
| `calendars.json` | holiday calendars (input data, nothing hardcoded) | `--calendars` |
| `market.json` | versioned market-data snapshot for the curve | `--market` |
| `demand.csv` | price/quantity observations for elasticity | `--demand` |
| `generate_demand.py` | reproduces `demand.csv` (seed 20261206, stdlib only) | — |

Every input file's SHA-256 is written in the report (`inputs[]`), and the snapshot id in
`market_data.snapshot_id`, so a result can always be traced back to its exact inputs.

## General rules

- Text is UTF-8 (a BOM is accepted). Dates are ISO `yyyy-MM-dd`.
- Numbers are plain decimals: `0.0425`, `-0.005`, `1e-3`. Percent signs, thousands separators, hex,
  `NaN` and `Infinity` are rejected. Rates, coupons and yields are **decimals** (0.05 = 5%).
- Prices are per **100 face**.
- An empty CSV cell (or JSON `null`) means "use the default".
- **Unknown field names are errors, never ignored.** A misspelt optional field such as `stubtype`
  would otherwise fall back to its default and misprice silently. In CSV an unknown column rejects the
  file; in JSON an unknown key rejects that record.
- CSV: first non-comment line is the header (case-insensitive). Lines starting with `#` and blank
  lines are skipped. Fields may be double-quoted (`"A,B"`, `""` for a quote).
- JSON term sheets: a top-level array of objects. Values may be strings, numbers or booleans.
  Duplicate keys, comments and `NaN` make the file invalid.

## Term sheets (`bonds.csv` / `*.json`)

| Field | Required | Default | Values |
|---|---|---|---|
| `id` | yes | | unique text; a repeat gives `DUPLICATE_ID` |
| `coupon_rate` | yes | | decimal in [0, 1]; 0 = zero-coupon bond |
| `issue_date` | yes | | first accrual date |
| `maturity_date` | yes | | must be after `issue_date` |
| `frequency` | yes | | `ANNUAL`, `SEMI_ANNUAL`, `QUARTERLY`, `MONTHLY` or 1/2/4/12. Also the yield compounding frequency for zero-coupon bonds |
| `day_count` | yes | | `30/360` (Bond Basis), `ACT/360`, `ACT/365F`, `ACT/ACT ICMA` |
| `stub_type` | no | `NONE` | `NONE`, `SHORT_FRONT`, `LONG_FRONT`, `SHORT_BACK`, `LONG_BACK`. `NONE` rejects a term that is not a whole number of periods |
| `end_of_month` | no | `false` | if true and the roll anchor is a month end, all dates are month ends |
| `payment_convention` | no | `FOLLOWING` | `UNADJUSTED`, `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING` |
| `calendar` | no | `WEEKENDS_ONLY` | a name from `calendars.json`, or the built-in `WEEKENDS_ONLY` |
| `adjust_accrual` | no | `false` | if true, accrual dates are business-day adjusted too |
| `redemption` | no | `100` | paid at maturity, per 100 face |
| `settlement_date` | no | market `reference_date` | must satisfy issue ≤ settlement < maturity. Required if no market file is given |
| `quote_type` | yes | | `CLEAN`, `DIRTY` (prices) or `YIELD` |
| `quote_value` | yes | | price > 0, or yield with 1 + y/f > 0 |

## Calendars (`calendars.json`)

```json
{"calendars": [{"name": "IN_FIXED_SAMPLE", "weekend": ["SATURDAY", "SUNDAY"],
                "coverage_start": "2020-01-01", "coverage_end": "2070-12-31",
                "holidays": ["2026-12-25", "..."]}]}
```

Asking a calendar about a date outside its coverage is an error (the record fails with
`INVALID_TERMS`) rather than a silent "no holiday". Any problem in this file rejects the whole file.
The sample calendar has only the fixed-date holidays 26 Jan, 15 Aug, 2 Oct and 25 Dec. It is **not**
an official exchange or RBI calendar.

## Market data (`market.json`)

```json
{"snapshot_id": "SYNTHETIC-INR-2026-12-04-v1", "label": "...", "reference_date": "2026-12-04",
 "calendar": "IN_FIXED_SAMPLE",
 "instruments": [
   {"type": "DEPOSIT", "id": "DEP-3M", "maturity": "2027-03-04", "rate": 0.0655, "day_count": "ACT/365F"},
   {"type": "PAR_BOND", "id": "PAR-2Y", "maturity": "2028-12-04", "coupon_rate": 0.068,
    "frequency": "SEMI_ANNUAL", "day_count": "30/360", "payment_convention": "FOLLOWING"}]}
```

- `snapshot_id` and `reference_date` are required, otherwise the file is rejected.
- Deposits: simple interest from the reference date, `DF = 1 / (1 + rate × dcf)`. ACT/ACT ICMA is not allowed.
- Par bonds: issued on the reference date, priced at 100. Node = last payment date.
- If an instrument is invalid or the bootstrap fails, the curve is reported `UNAVAILABLE` with the
  reason. Bonds are still priced from their own quotes, and each bond's curve section says why it has
  no curve price or Z-spread.

## Demand data (`demand.csv`)

Columns `price,quantity`, both > 0. `#` lines are copied to the report as `data_notes` (used to label
data as SYNTHETIC). Bad rows are listed in `rows_rejected` and left out; `n` reports how many rows
were used. Fewer than 3 usable rows, or prices that are all the same, give `status: REJECTED`.

## Errors

A bad record never stops the batch. It appears in `bonds[]`, in input order, as
`{"status": "FAILED", "line": N, "error": {"code": ..., "message": ...}}`.

| Code | Meaning |
|---|---|
| `PARSE_ERROR` | wrong column count, missing field, bad number/date/enum, non-positive price |
| `DUPLICATE_ID` | id already used by an earlier record |
| `UNKNOWN_CALENDAR` | calendar not defined |
| `INVALID_TERMS` | maturity not after issue, coupon outside [0, 1], irregular term with stub `NONE`, date outside calendar coverage |
| `PRICING_ERROR` | settlement before issue or at/after maturity, 1 + y/f ≤ 0 |
| `SOLVER_ERROR` | no yield reproduces the price (e.g. a price below every attainable price) |
| `INTERNAL_ERROR` | unexpected failure; reported, never swallowed |

Whole-file problems (unreadable file, malformed JSON, unknown CSV column, bad calendar file, market
file without `snapshot_id`) stop the run with exit code 3. Exit codes: 0 success (record failures are
in the report), 1 with `--strict` if any record failed, 2 usage error, 3 unusable input file.
