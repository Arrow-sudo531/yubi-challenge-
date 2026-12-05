# Yubi Challenge – High-Precision Bond Pricing Engine

A deterministic bond pricing engine: term sheet in, auditable cash-flow schedule, prices, yield
and risk measures out. Same inputs, market-data snapshot and configuration always give
byte-identical output.

> Status: steps 1–7 done (day counts, schedules, pricing, yield/risk, curve, elasticity, CLI/I/O and
> parallel batch). Benchmarks and final write-up come in step 8.

## Run

Requirements: Docker and make. No local JDK or Maven needed.

```sh
make run     # build image (compiles + runs all tests) and run on sample data, network disabled
make test    # full test suite inside the pinned build image
make bench   # long benchmarks (kept out of `make run`)
```

Without Docker (needs JDK 21): `./mvnw verify` (Windows: `mvnw.cmd verify`).

`make run` writes `out/report.json` and prints a summary such as
`priced 17 of 30 records; 13 failed (see bonds[].error)`. The 13 failures are deliberately broken
sample records, one or more per error code.

### CLI

```sh
java -jar bond-engine.jar run        --data DIR [--out FILE] [--threads N] [--strict]
java -jar bond-engine.jar price      --bonds FILE [--calendars FILE] [--market FILE] [--out FILE] [--threads N] [--strict]
java -jar bond-engine.jar elasticity --demand FILE [--out FILE]
java -jar bond-engine.jar version
```

Input schema, defaults, error codes and exit codes: [data/README.md](data/README.md).
The report states its conventions (`conventions`), identifies every input by SHA-256, and lists each
bond's cash flows with their accrual fractions and discount periods. It contains no timestamps or
thread counts, so the output is byte-identical for any `--threads` (tested).

### Measured build time (`docker build --no-cache`, 12-core Windows 11 host, Docker 29.10.1)

| Scenario | Total | Breakdown |
|---|---|---|
| Base images already present | **59.7 s** | Maven download + compile + 77 tests: 55.5 s |
| Clean machine (no images, no cache) | 585 s | image download 513 s on a slow link; Maven step 47.5 s |

Run time after the build: 1.0 s (`docker run --network none`). The clean-machine figure is
dominated by downloading about 400 MB of base images, so it depends on bandwidth.

## Layout

```
src/main/java/com/yubi/bond/   production code (cli, ... more packages per step)
tests/java/                     unit, edge-case, invariant and property tests (Maven testSourceDirectory)
data/                           sample evaluation inputs
```

## Reproducibility

- Java 21 (`maven.compiler.release=21`); Maven 3.9.16 via wrapper (SHA-256 checked) and in the build image.
- Every dependency and plugin is pinned to an exact version; `maven-enforcer-plugin` rejects
  ranges, SNAPSHOTs, unversioned plugins and non-21 JDKs.
- Base images pinned by tag and digest (see `Dockerfile`).
- `make run` executes the container with `--network none`.
- `project.build.outputTimestamp` is fixed, so the jar is byte-reproducible.
