Submission Header: Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: Aman Shakya
Institution & Roll Identifier: VIT Bhopal University | 23BCG10119
GitHub Repository Link: https://github.com/Arrow-sudo531/yubi-challenge-
Target Commit Hash: d51e29226e7e8b644c3ecf31ada628fc59bf3982

## 1. Problem Definition
Price fixed-rate and zero-coupon bonds deterministically. The engine turns term sheets, holiday calendars and a versioned market snapshot into a reproducible cash-flow schedule. It then produces accrued interest, clean and dirty price, yield, durations, convexity, DV01, curve price and Z-spread, plus a log-log price-elasticity estimate. The same inputs always give the same bytes.

## 2. Solution Approach with use case
A desk uploads end-of-day term sheets (CSV or JSON) with clean prices. The engine solves each yield, prices off the bootstrapped curve and reports the Z-spread. The report records every input's SHA-256 and the snapshot id, so an auditor can reproduce any number later. Bad records get a per-record error code and line number while the rest of the batch prices.

## 3. User Interface Design
CLI: `run --data DIR`, `price`, `elasticity`, `bench`, `version`. The output is one JSON report: stated conventions, curve nodes with repricing errors, per-bond cash flows and a summary by error code. Exit codes: 0 ok, 1 `--strict` failures, 2 usage, 3 unusable file. Unknown input fields are rejected, never silently defaulted. The schema is in `data/README.md`.

## 4. System Architecture & Technical Approach
Java 21 records and sealed types, layered: daycount → calendar → schedule → pricing → risk → curve → engine → io/cli.
- ACT/ACT ICMA counts coupon periods in O(1).
- Schedule dates are computed from an anchor, so day-of-month never drifts.
- Street yield `P = Σ CF·(1+y/f)^(−t)`, solved by Newton on ln P inside a bisection bracket.
- Curve: bootstrap of deposits and par bonds; log-linear discount factors; flat-forward extrapolation, flagged per bond.
- Elasticity: OLS with a Student-t CI; rejects n < 3 or constant prices; regression is not causation.
- Determinism: `StrictMath`, no clocks, a hand-ordered JSON writer with shortest round-trip doubles, pinned versions and image digests, `--network none`, and a reproducible jar.

## 5. Invariants, Concurrency & Edge Conditions
All 199 tests run inside `docker build`; a failure fails the build.
- **Invariants (jqwik, logged seed 20261206):** price → yield → price round trip, price strictly decreasing in yield, par on a coupon date, accrued zero on coupon dates, dirty = clean + accrued, the curve reprices its inputs, and the Z-spread round trip.
- **References:** QuantLib 1.44, SciPy and mpmath values from scripts in `tests/reference/`.
- **Edge cases:** leap day, end of February, day 31 in 30/360, all stub types, zero coupon, negative yield, 1+y/f ≤ 0, settlement at or after maturity, malformed data, an unreachable price.
- **Concurrency:** pricing is a pure function of immutable records, run as an ordered stream on a dedicated ForkJoinPool. On 3,000 bonds, sequential output and 2/3/8/32 threads are byte-identical, and the Linux container and the Windows JVM give the same SHA-256.

## 6. Empirical Benchmarks & Performance Metrics
Measured in Docker (Ryzen 5 5500U laptop, 6 cores / 12 threads, Temurin 21) on a SYNTHETIC seeded portfolio. Each bond is fully priced, including the Z-spread.
- Latency per bond: p50 21.7 µs, p95 171 µs, p99 243 µs.
- 1,000 bonds: 23.5k/s on 1 thread → 74.0k/s on 8 threads (3.15×).
- 10,000 bonds (10× base): 20.0k/s → 66.9k/s on 12 threads (3.35×).
- Output was identical in every configuration.
- `docker build --no-cache` (images present, empty Maven cache, all tests): 65.4 s. A clean machine adds the image download (513 s measured on a slow link).

## 7. Trade-Off Analysis & Scalability Limits
- **double, not BigDecimal:** day counts are exact integers, and QuantLib comparisons pass at tolerances of 1e-10 or tighter.
- **Sub-linear speedup:** logs showed 25 GC pauses (924 ms) at 10k bonds and only 6 physical cores. The next gain is fewer allocations, not more threads.
- **Memory:** results are held in memory; very large books need streaming output.
- **Not implemented:** call/put, amortisation, settlement lag, ex-coupon periods.
- **Synthetic data:** the sample calendar is illustrative only.

## 8. AI Assistance Audit Log
Claude (Anthropic) was my coding assistant. `AI_LOG.md` records seven real mistakes, each with how it was found and how it was fixed. Examples:
- The yield solver used an absolute tolerance and failed to converge on a 432-flow bond. A property test found it; the fix was a relative tolerance and Newton on ln P.
- SciPy's t quantile, used as ground truth, was off by 4e-11. mpmath exposed it.
- ACT/ACT ICMA was summed period by period, so settlement was O(n²) and one test took 44 s. It is now O(1).
- An unknown-column check skipped header-only files. A test caught it.

Reference values were always generated independently, never copied from engine output.
