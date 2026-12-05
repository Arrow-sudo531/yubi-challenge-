"""Independent cross-check of DayCountTest expected values using QuantLib-Python.

Run:  pip install QuantLib==1.44 && python tests/reference/daycount_reference.py
Each line prints QuantLib's value, the value asserted in DayCountTest, and OK/MISMATCH.
Exit code is non-zero on any mismatch. Not part of the Maven build (keeps the build offline
and Java-only); the output is recorded in tests/reference/daycount_reference.txt.
"""
import sys

import QuantLib as ql


def d(iso):
    y, m, dd = map(int, iso.split("-"))
    return ql.Date(dd, m, y)


cases = []  # (label, quantlib_value, expected_in_java_test)

bb = ql.Thirty360(ql.Thirty360.BondBasis)
for s, e, days in [
    ("2023-03-15", "2024-03-15", 360), ("2024-01-31", "2024-02-28", 28),
    ("2024-01-31", "2024-02-29", 29), ("2024-01-31", "2024-03-31", 60),
    ("2024-01-30", "2024-03-31", 60), ("2024-01-29", "2024-03-31", 62),
    ("2023-02-28", "2023-03-31", 33), ("2024-02-29", "2024-08-31", 182),
    ("2024-05-31", "2024-05-31", 0),
]:
    cases.append((f"30/360 BB {s}->{e}", bb.yearFraction(d(s), d(e)), days / 360.0))

a360, a365 = ql.Actual360(), ql.Actual365Fixed()
cases += [
    ("ACT/360 2024 full year", a360.yearFraction(d("2024-01-01"), d("2025-01-01")), 366 / 360.0),
    ("ACT/360 2024 H1", a360.yearFraction(d("2024-01-01"), d("2024-07-01")), 182 / 360.0),
    ("ACT/365F 2023", a365.yearFraction(d("2023-01-01"), d("2024-01-01")), 1.0),
    ("ACT/365F 2024", a365.yearFraction(d("2024-01-01"), d("2025-01-01")), 366 / 365.0),
]

icma = ql.ActualActual(ql.ActualActual.ISMA)


def icma_yf(s, e, ref_s, ref_e):
    return icma.yearFraction(d(s), d(e), d(ref_s), d(ref_e))


cases += [
    ("ICMA regular semi", icma_yf("2003-11-01", "2004-05-01", "2003-11-01", "2004-05-01"), 0.5),
    ("ICMA partial regular", icma_yf("2003-11-01", "2003-11-10", "2003-11-01", "2004-05-01"), 9 / 364),
    ("ICMA short first annual", icma_yf("1999-02-01", "1999-07-01", "1998-07-01", "1999-07-01"), 150 / 365),
    ("ICMA long first annual", icma_yf("2002-08-15", "2003-07-15", "2002-07-15", "2003-07-15"), 334 / 365),
    ("ICMA long first semi", icma_yf("2002-08-15", "2003-07-15", "2003-01-15", "2003-07-15"), 153 / 368 + 0.5),
    ("ICMA EOM semi", icma_yf("2024-06-30", "2024-12-31", "2024-06-30", "2024-12-31"), 0.5),
]

bad = 0
print(f"QuantLib {ql.__version__}")
for label, qlv, expected in cases:
    ok = abs(qlv - expected) <= 1e-14
    bad += not ok
    print(f"{'OK      ' if ok else 'MISMATCH'} {label:<36} quantlib={qlv:.17g} test={expected:.17g}")
print(f"{len(cases) - bad}/{len(cases)} match")
sys.exit(1 if bad else 0)
