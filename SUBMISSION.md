Submission Header: Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: Aman Shakya
Institution & Roll Identifier: VIT Bhopal University | 23BCG10119
GitHub Repository Link: https://github.com/Arrow-sudo531/yubi-challenge-
Target Commit Hash: c970a194620b3b5ce9e05bd9f643e29d508b6ecf

## 1. Problem Definition
Price fixed-rate, zero-coupon, amortizing and callable/puttable bonds deterministically. From term sheets, holiday calendars and a versioned market snapshot it builds reproducible cash-flow schedules, then produces accrued interest, clean and dirty price, yield, durations, convexity, DV01, curve price and Z-spread, plus a log-log price-elasticity estimate. The same inputs always give the same bytes.

## 2. Solution Approach with use case
A desk uploads end-of-day term sheets (CSV or JSON) with prices. The engine solves yields, prices off the bootstrapped curve and reports Z-spreads. The report records every input's SHA-256 and the snapshot id, so an auditor can reproduce any number later. Bad records get an error code and line number; the rest still price.

## 3. User Interface Design
CLI: `run --data DIR`, `price`, `elasticity`, `bench`, `version`. Output: one JSON report with conventions, curve nodes and repricing errors, per-bond cash flows and an error-code summary. Exit codes: 0 ok, 1 `--strict` failures, 2 usage, 3 unusable file. Inputs tolerate other header styles, aliases (`ISIN`, `ytm`), `%` rates and day-first dates; probable field-name typos are rejected, never defaulted. `make run DATA=dir` prices any folder; file roles are detected. Schema: `data/README.md`.

## 4. System Architecture & Technical Approach
Java 21 records and sealed types, layered: daycount → calendar → schedule → pricing → risk → curve → engine → io/cli.
- ACT/ACT ICMA counts coupon periods in O(1).
- Schedule dates are computed from an anchor, so day-of-month never drifts.
- Street yield `P = Σ CF·(1+y/f)^(−t)`, solved by Newton on ln P inside a bisection bracket.
- Curve: bootstrap of deposits and par bonds; log-linear discount factors; flat-forward extrapolation, flagged per bond.
- Amortization: coupons on outstanding face. Calls/puts: yield to each exercise date and yield to worst (no option model).
- Elasticity: OLS with a Student-t CI; rejects n < 3 or constant prices; regression is not causation.
- Determinism: `StrictMath`, no clocks, hand-ordered JSON with round-trip doubles, pinned versions and digests, `--network none`, reproducible jar.

## 5. Invariants, Concurrency & Edge Conditions
All 219 tests run inside `docker build`; a failure fails the build.
- **Invariants (jqwik, logged seed 20261206):** price → yield → price round trip, price strictly decreasing in yield, par on a coupon date, accrued zero on coupon dates, dirty = clean + accrued, the curve reprices its inputs, the Z-spread round trip, and an amortizing bond equals its portfolio of bullets.
- **References:** QuantLib 1.44 (including amortization and yield to call), SciPy and mpmath, from scripts in `tests/reference/`.
- **Edge cases:** leap day, end of February, day 31 in 30/360, all stub types, zero coupon, negative yield, 1+y/f ≤ 0, settlement ≥ maturity, malformed data, unreachable prices.
- **Concurrency:** pricing is a pure function of immutable records, run as an ordered stream on a dedicated ForkJoinPool. Sequential and 2–32-thread output are byte-identical (3,000 bonds); Linux container and Windows JVM SHA-256s match.

## 6. Empirical Benchmarks & Performance Metrics
Docker, Ryzen 5 5500U laptop (6 cores / 12 threads), SYNTHETIC seeded portfolio, full pricing including Z-spread.
- Latency per bond: p50 26.5 µs, p95 220 µs, p99 327 µs.
- 1,000 bonds: 19.2k/s on 1 thread → 68.1k/s on 12 threads (3.54×).
- 10,000 bonds (10× base): 18.3k/s → 57.5k/s on 8 threads (3.15×).
- Output was identical in every configuration.
- `docker build --no-cache` (images present, empty Maven cache, all tests): 64-74 s. A clean machine adds the image download (513 s measured on a slow link).

## 7. Trade-Off Analysis & Scalability Limits
- **double, not BigDecimal:** day counts are exact integers, and QuantLib comparisons pass at tolerances of 1e-10 or tighter.
- **Sub-linear speedup:** 25 GC pauses (924 ms) at 10k bonds and 6 physical cores; the next gain is fewer allocations.
- **Memory:** results are held in memory; very large books need streaming output.
- **Not implemented:** option-adjusted (volatility) pricing, settlement lag, ex-coupon periods.
- **Synthetic data:** the sample calendar is illustrative only.

## 8. AI Assistance Audit Log
Claude (Anthropic) was my coding assistant. `AI_LOG.md` records ten real mistakes, each with detection and fix. Examples:
- An absolute solver tolerance failed on a 432-flow bond; a property test found it; fixed with a relative tolerance and Newton on ln P.
- SciPy's t quantile, used as ground truth, was off by 4e-11. mpmath exposed it.
- ACT/ACT ICMA was summed period by period, so settlement was O(n²) and one test took 44 s. It is now O(1).
- Converting `6.12%` by dividing by 100 changed the last bit; it is now an exact decimal shift.

Reference values were generated independently, never copied from engine output.
