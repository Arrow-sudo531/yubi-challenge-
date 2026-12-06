# Yubi Challenge – High-Precision Bond Pricing Engine

A deterministic bond pricing engine. A term sheet goes in. Out come an auditable cash-flow schedule,
clean and dirty prices, yield, durations, convexity, DV01, curve price and Z-spread. Same inputs,
market-data snapshot and configuration always give **byte-identical** output, for any thread count
and on any platform (checked: Linux container and Windows JVM give the same SHA-256).

## Run

Requirements: Docker and make. No local JDK or Maven needed.

```sh
make run                 # build image (compiles + runs all 219 tests), then price data/ offline -> out/report.json
make run DATA=my/dir     # same, but price your own folder (file names detected; see data/README.md)
make test                # full test suite inside the pinned build image
make bench               # latency / throughput / speedup benchmarks -> out/bench.json (not part of make run)
```

**No `make`?** The same thing with Docker only (Linux/macOS shell or Git Bash):

```sh
docker build -t yubi-bond-engine:1.0.0 . && mkdir -p out && docker run --rm --network none yubi-bond-engine:1.0.0 > out/report.json
```

Windows PowerShell (mounts `out/` so the report bytes are not re-encoded by the shell):

```powershell
docker build -t yubi-bond-engine:1.0.0 . ; mkdir -Force out ; docker run --rm --network none -v "${PWD}/out:/out" yubi-bond-engine:1.0.0 run --data /app/data --out /out/report.json
```

Your own data: add `-v /abs/path/to/dir:/input:ro` and use `run --data /input` (or `price --bonds /input/file.csv`).

Without Docker (needs JDK 21): `./mvnw verify` (Windows: `mvnw.cmd verify`), then
`java -jar target/bond-engine.jar run --data data`.

`make run` prints `priced 20 of 33 records; 13 failed (see bonds[].error)`. The 13 failures are
sample records broken on purpose, covering every error code.

### CLI

```sh
bond-engine run        --data DIR [--out FILE] [--threads N] [--strict]
bond-engine price      --bonds FILE [--calendars FILE] [--market FILE] [--out FILE] [--threads N] [--strict]
bond-engine elasticity --demand FILE [--out FILE]
bond-engine bench      --data DIR [--sizes 1000,10000] [--threads 1,2,4,8] [--reps 5] [--seed N]
bond-engine version
```

Input schema (CSV and JSON), defaults, error codes and exit codes: **[data/README.md](data/README.md)**.
Out-of-sample files need not copy our layout: header names in any style and common aliases
(`ISIN`, `Coupon Rate`, `maturity`, `price`, `ytm`, ...), `;`/tab separators, `7.25%` rates and
day-first or `04-Dec-2026` dates are accepted. A probable typo of a field name is rejected (never
silently defaulted); unrelated columns are ignored and listed under `inputs[].warnings`.
Exit codes: 0 success, 1 with `--strict` if any record failed, 2 usage error, 3 unusable input file.

## Conventions (also written into every report under `conventions`)

| Quantity | Definition |
|---|---|
| Units | prices, accrued, flows, DV01 per 100 face; rates, yields, spreads as decimals |
| Day counts | 30/360 Bond Basis, ACT/360, ACT/365F, ACT/ACT ICMA (sum over notional periods; handles short and long stubs) |
| Schedule | backward roll from maturity for front stubs, forward from issue for back stubs; each date computed from the anchor (no day-of-month drift); EOM rule only when the anchor is a month end; Following / Modified Following / Preceding on payment dates; calendars are input data with a coverage range |
| Accrued | `outstanding · c · DC(accrual start, settlement)` (outstanding = 100 unless amortizing), zero on a coupon date, no ex-coupon period |
| Amortization | principal repaid on coupon dates, per 100 original face; coupons accrue on the face outstanding at period start; prices per 100 original face (QuantLib quotes per 100 outstanding; the reference script converts) |
| Calls / puts | workout analysis, no option model: yield to each exercise date reproduces the dirty price with the bond redeemed there at the exercise price; yield to worst = min(YTM, yields to call); puts reported, not in the worst case |
| Dirty / clean | street (ICMA) yield: `P = Σ CF_i (1 + y/f)^(-t_i)`, `t_i` = coupon periods from settlement to accrual end on the regular grid; `clean = dirty − accrued` |
| Yield solver | safeguarded Newton on `ln P` inside a bisection bracket; relative price tolerance 1e-11 · max(1, P/100), yield-step tolerance 1e-14; ≤ 100 iterations, else `SOLVER_ERROR` |
| Risk | Macaulay and modified duration (years), convexity (years²), `DV01 = −dP/dy · 1bp` (analytic, first order) |
| Curve | bootstrap from deposits (simple interest) and par bonds; log-linear discount factors in ACT/365F time; **flat-forward extrapolation** beyond the last node, flagged per bond (`uses_extrapolation`) |
| Curve price / Z-spread | `Σ CF_i DF(pay_i) / DF(settle)`; Z-spread is a constant added to continuously compounded zero rates (QuantLib `BondFunctions.zSpread` definition) |
| Elasticity | OLS of `ln Q` on `ln P`, slope ± SE, 95% CI with Student t(n−2), n; rejects n < 3 or constant price; sample data labelled SYNTHETIC; regression is association, not causation |

Scope: fixed-rate and zero-coupon bonds, bullet or amortizing, with optional call and put
schedules (workout yields; no volatility model, so no OAS). Settlement lag is not applied (settlement
is given or defaults to the market reference date). No ex-coupon periods.

## How correctness is checked (219 tests, all run inside `docker build`; any failure fails the build)

- **External references.** QuantLib 1.44 provides day counts, schedules, prices, accrued, yields,
  durations, convexity, BPV, the bootstrapped curve and the Z-spread. SciPy 1.15.3 provides the
  regression, and mpmath 1.3.0 the t quantiles at 50 digits. QuantLib's `AmortizingFixedRateBond`
  checks amortization, and a QuantLib bond cut at the call date checks yield to call. The scripts and their outputs are in
  `tests/reference/` (rerunnable, with versions recorded).
- **Invariants (jqwik property tests, fixed logged seed 20261206).**
  - price → yield → price round trip within `1e-11·max(1, P/100) + 2·|dP/dy|·1e-14` per 100, ≤ 20 iterations
  - price strictly decreasing in yield
  - par on a coupon date when coupon = yield
  - accrued zero on every coupon date
  - dirty = clean + accrued
  - the curve reprices its inputs (max error in the report)
  - Z-spread round trip
  - an amortizing bond equals the portfolio of bullet bonds maturing on its repayment dates (price and accrued)
  - yield to call equals the yield of a bullet bond redeeming at the call price on the call date
  - durations and convexity match finite differences
  - sequential and parallel output byte-identical (3,000-record portfolio, threads 1/2/3/8/32)
- **Edge cases:**
  - leap day and end of February
  - day 31 in 30/360
  - short and long, front and back stubs
  - zero coupon
  - negative yield
  - `1 + y/f ≤ 0`
  - settlement at or after maturity
  - dates outside calendar coverage
  - malformed numbers and dates, unknown fields, duplicate ids, missing data
  - an unreachable price and solver non-convergence
  - constant-price and too-small demand data
  - other header styles, aliases, separators, date and rate formats; typos vs unrelated columns
  - data folders with other file names (detected by content; ambiguity is an error)
- `SUBMISSION.md` ≤ 800 words is a test too.

## Benchmarks (`make bench`, measured 2026-12-06)

Environment:
- Docker Desktop with the WSL2 kernel 6.18 on a Windows 11 laptop
- AMD Ryzen 5 5500U (6 cores / 12 threads); the container sees 12 CPUs
- Temurin JRE 21.0.13, ParallelGC, default max heap 796 MB

Workload: a SYNTHETIC seeded portfolio covering all frequencies, day counts and stub types, with
maturities of 1–40 years. Base load is 1,000 bonds, and 10,000 is 10×. Each bond is fully priced:
settle, yield solve (75% of quotes are prices), risk, curve price and Z-spread. Figures are medians
of 5 runs after a 3 s warm-up.

Single-thread latency per bond (1,000 bonds): **p50 26.5 µs, p95 220 µs, p99 327 µs**
(max 516 µs, mean 56 µs). The tail comes from long monthly bonds with up to 480 flows.

| Bonds | 1 thread | 2 | 4 | 8 | 12 | Best speedup |
|---|---|---|---|---|---|---|
| 1,000 | 52.0 ms (19.2k/s) | 33.8 ms | 26.5 ms | 17.0 ms | **14.7 ms (68.1k/s)** | 3.54× @ 12 |
| 5,000 | 265 ms (18.8k/s) | 192 ms | 143 ms | 107 ms | **84.3 ms (59.3k/s)** | 3.15× @ 12 |
| 10,000 (10×) | 548 ms (18.3k/s) | 332 ms | 246 ms | **174 ms (57.5k/s)** | 226 ms | 3.15× @ 8 |

`output_identical: true` for every configuration (SHA-256 of the full report).

Re-measured after adding amortization and call/put support (about 10-20% slower than the first
run, within this laptop's run-to-run spread; e.g. the 10,000-bond 12-thread median 226 ms has a min of
131 ms). Why the speedup is sub-linear, from measurements: an earlier run at 10,000 bonds with GC logging recorded
25 GC pauses totalling 924 ms, and a single 102 ms pause appeared as the latency maximum.
Run-to-run spread on this laptop is wide (min 139 ms against a median of 187 ms at 6 threads). With
only 6 physical cores, 12 threads was slower than 6 in that rerun. Pricing allocates per flow
(`LocalDate`, cash-flow records), so the next optimisation would be fewer allocations, not more threads.

## Measured build time (`docker build --no-cache`)

Host: the same laptop with Docker Desktop. `make` is not installed on it, so the commands that
`make run` executes were timed directly.

| Scenario | Total | Breakdown |
|---|---|---|
| Base images present, **empty Maven cache** (cache mount pruned) | **74 s** (64-74 s over three runs) | Maven step (download all dependencies, compile, 219 tests): 70.3 s; base images **not** downloaded |
| Clean machine (no images, no cache), measured at step 1 | 585 s | base-image download 513 s (about 400 MB on a slow link); Maven step 47.5 s |

A container run of the sample data takes about 2 s. The 3-minute budget holds whenever the two
pinned base images download in under about 110 s. On a clean machine the time is dominated by
image download, so it depends on bandwidth.

## Layout

```
src/main/java/com/yubi/bond/
  daycount/  calendar/  schedule/    conventions, calendars, schedule generation
  instrument/  pricing/  risk/       bond, cash flows, prices, yield solver, risk measures
  curve/                             bootstrap, discount curve, curve pricing, Z-spread
  elasticity/                        log-log OLS, Student t
  engine/                            records, results, error codes, parallel batch engine
  io/                                CSV/JSON readers, input hashing, deterministic report writer
  bench/  cli/                       benchmarks, command line
tests/java/                          unit, edge-case, invariant and property tests (Maven testSourceDirectory)
tests/reference/                     QuantLib / SciPy / mpmath scripts and their outputs
data/                                sample inputs (illustrative / SYNTHETIC) and schema docs
AI_LOG.md                            AI assistance audit log (real mistakes, how found, fix)
```

## Reproducibility

- Java 21 (`maven.compiler.release=21`); Maven 3.9.16 via wrapper (SHA-256 checked) and in the build image.
- Every dependency and plugin is pinned to an exact version. `maven-enforcer-plugin` rejects
  ranges, SNAPSHOTs, unversioned plugins and non-21 JDKs. Compiled with `-Xlint:all -Werror`.
- Base images are pinned by tag and digest (see `Dockerfile`). The runtime container uses `--network none`.
- `project.build.outputTimestamp` is fixed, so the jar is byte-reproducible.
- Numerics use `StrictMath`, and day counts are exact integer arithmetic. The report has no clocks,
  randomness or thread counts, and every input file is identified by SHA-256 and the market snapshot id.
