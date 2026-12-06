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

`run --data DIR` uses these standard names when present. Otherwise each other `.csv`, `.tsv` or
`.json` file in the folder is classified by content: JSON with `calendars` is a calendar file, JSON
with `snapshot_id` or `instruments` is market data, a CSV with a price and a quantity column is
demand data, and anything else is term sheets. Two files for the same role is an error naming both
(the engine never guesses between files); each detected file is reported on stderr.

Every input file's SHA-256 is written in the report (`inputs[]`), and the snapshot id in
`market_data.snapshot_id`, so a result can always be traced back to its exact inputs.

## General rules

- Text is UTF-8 (a BOM is accepted).
- **Dates**: ISO `2026-12-04` is preferred. Also accepted: `2026/12/04`, `20261204`,
  `2026-12-04T00:00:00`, `04-Dec-2026` / `4 December 2026`, and day-first `04-12-2026` / `04/12/2026` /
  `04.12.2026` (Indian and European order). A day-first date whose second number is above 12 is
  month-first (US) data and is rejected, never reinterpreted. Impossible dates (`2031-02-30`) are rejected.
- Numbers are plain decimals: `0.0425`, `-0.005`, `1e-3`. Thousands separators, hex, `NaN` and
  `Infinity` are rejected. Rates, coupons and yields are **decimals** (0.05 = 5%) or carry an explicit
  percent sign (`5%`, read exactly as 0.05). A bare `5` is never rescaled: as a coupon it fails the
  [0, 1] range check.
- Prices are per **100 original face**.
- An empty CSV cell (or JSON `null`) means "use the default".
- CSV: first non-comment line is the header. Separator is a comma, or `;` / tab if the header has no
  comma. Lines starting with `#` and blank lines are skipped. Fields may be double-quoted (`"A,B"`).
- JSON term sheets: a top-level array of objects, or an object with one array field
  (`{"bonds": [...]}`). Values are strings, numbers or booleans; schedules may also be arrays (below).
  Duplicate keys, comments and `NaN` make the file invalid.

### Field names

Header names are matched in any style: `Coupon Rate`, `couponRate`, `COUPON-RATE` and `coupon_rate`
are the same field. Common aliases are accepted, for example `isin`/`bond_id` → `id`, `coupon` →
`coupon_rate`, `maturity` → `maturity_date`, `issue`/`dated_date` → `issue_date`, `freq` →
`frequency`, `basis`/`daycount` → `day_count`, `bdc` → `payment_convention`, `settlement`/`value_date`
→ `settlement_date`, `price` → `clean_price`, `full_price` → `dirty_price`, `ytm` → `yield`,
`calls` → `call_schedule`, `puts` → `put_schedule` (full table: `FieldNames.ALIASES`). An exact name
wins over an alias.

- **A probable misspelling is an error, never ignored** (edit distance ≤ 1, or ≤ 2 for long names,
  e.g. `stub_tpye`, `day_cuont`): it would otherwise fall back to its default and misprice silently. In
  CSV it rejects the file; in JSON that record. The message says which field was probably meant.
- **An unrelated column** (`issuer`, `rating`, ...) is ignored, and listed in the report under
  `inputs[].warnings` and on stderr, so nothing is dropped silently.

## Term sheets (`bonds.csv` / `*.json`)

| Field | Required | Default | Values |
|---|---|---|---|
| `id` | yes | | unique text; a repeat gives `DUPLICATE_ID` |
| `coupon_rate` | yes | | decimal in [0, 1] or `7.25%`; 0 = zero-coupon bond |
| `issue_date` | yes | | first accrual date |
| `maturity_date` | yes | | must be after `issue_date` |
| `frequency` | yes | | `ANNUAL`, `SEMI_ANNUAL`, `QUARTERLY`, `MONTHLY` or 1/2/4/12 (also `half-yearly`, `yearly`, `Q`, `6M`, ...). Also the yield compounding frequency for zero-coupon bonds |
| `day_count` | yes | | `30/360` (Bond Basis), `ACT/360`, `ACT/365F`, `ACT/ACT ICMA`; spellings such as `Actual/365 Fixed`, `A/360`, `ACT/ACT ISMA` are accepted. Plain `ACT/ACT` means ICMA. `30E/360`, `30/360 ISDA` and `ACT/ACT ISDA` are different conventions and are rejected |
| `stub_type` | no | `NONE` | `NONE`, `SHORT_FRONT`, `LONG_FRONT`, `SHORT_BACK`, `LONG_BACK`. `NONE` rejects a term that is not a whole number of periods |
| `end_of_month` | no | `false` | if true and the roll anchor is a month end, all dates are month ends |
| `payment_convention` | no | `FOLLOWING` | `UNADJUSTED`, `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING` |
| `calendar` | no | `WEEKENDS_ONLY` | a name from `calendars.json`, or the built-in `WEEKENDS_ONLY` |
| `adjust_accrual` | no | `false` | if true, accrual dates are business-day adjusted too |
| `redemption` | no | `100` | paid at maturity per 100 of the face still outstanding |
| `settlement_date` | no | market `reference_date` | must satisfy issue ≤ settlement < maturity. Required if no market file is given |
| `quote_type` | yes* | | `CLEAN`, `DIRTY` (prices) or `YIELD` (also `clean price`, `full price`, `YTM`) |
| `quote_value` | yes* | | price > 0, or yield with 1 + y/f > 0 (decimal or `%`) |
| `clean_price` / `dirty_price` / `yield` | * | | shorthand: exactly one of these instead of `quote_type` + `quote_value` |
| `amortization` | no | none | principal repaid per 100 **original** face on coupon dates before maturity: `2027-06-30:20;2028-06-30:20`. Amounts > 0, total < 100. Coupons accrue on the face outstanding at the start of each period; the final redemption repays the rest |
| `call_schedule` | no | none | issuer calls, price per 100 outstanding face, on coupon dates before maturity: `2029-03-15:101;2031-03-15:100` |
| `put_schedule` | no | none | holder puts, same format |

&ast; Give either `quote_type` + `quote_value`, or exactly one shorthand column.

Schedules: items separated by `;` or `|`, date and value by `:` or `=`. In JSON a schedule may also be
an array: `"call_schedule": [{"date": "2029-03-15", "price": 101}]` (`"amount"` for amortization).

**Calls and puts** produce a `workouts` section (no option model; no volatility input exists): for each
future exercise date, the yield that reproduces the bond's dirty price if it is redeemed then, and the
clean price at the yield to maturity. `yield_to_worst` = lowest of the yield to maturity and the yields
to call; `clean_price_to_worst` likewise. Puts are the holder's option, so they are reported but do
not enter the worst case. Exercise dates on or before settlement are counted as expired.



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

One price column (`price`, `unit_price`, `avg_price`, ...) and one quantity column (`quantity`, `qty`,
`units_sold`, `volume`, ...), any header style, both > 0. Other columns (e.g. a date) are ignored and
named in `data_notes`. `#` lines are copied to the report as `data_notes` (used to label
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
| `INVALID_TERMS` | maturity not after issue, coupon outside [0, 1], irregular term with stub `NONE`, date outside calendar coverage, amortization/call/put date not a coupon date, amortization ≥ 100 |
| `PRICING_ERROR` | settlement before issue or at/after maturity, 1 + y/f ≤ 0 |
| `SOLVER_ERROR` | no yield reproduces the price (e.g. a price below every attainable price) |
| `INTERNAL_ERROR` | unexpected failure; reported, never swallowed |

Whole-file problems (unreadable file, malformed JSON, a misspelt CSV column, bad calendar file, market
file without `snapshot_id`) stop the run with exit code 3. Exit codes: 0 success (record failures are
in the report), 1 with `--strict` if any record failed, 2 usage error, 3 unusable input file.
