"""Reference yields and risk measures for YieldAndRiskTest, computed with QuantLib-Python.

Run:  pip install QuantLib==1.44 && python tests/reference/risk_reference.py
Output is recorded in tests/reference/risk_reference.txt. Same bonds and conventions as
pricing_reference.py (yield compounded at coupon frequency, ICMA time basis).
"""
import QuantLib as ql


def d(iso):
    y, m, dd = map(int, iso.split("-"))
    return ql.Date(dd, m, y)


FREQ = {1: (ql.Annual, ql.Period(12, ql.Months)), 2: (ql.Semiannual, ql.Period(6, ql.Months)),
        4: (ql.Quarterly, ql.Period(3, ql.Months))}


def case(label, issue, mat, f, coupon, dc_name, settle, clean, rule=ql.DateGeneration.Backward, next_to_last=None):
    ql_freq, tenor = FREQ[f]
    sched = ql.Schedule(d(issue), d(mat), tenor, ql.NullCalendar(), ql.Unadjusted, ql.Unadjusted, rule, False,
                        ql.Date(), d(next_to_last) if next_to_last else ql.Date())
    icma = ql.ActualActual(ql.ActualActual.ISMA, sched)
    coupon_dc = {"ICMA": icma, "30/360": ql.Thirty360(ql.Thirty360.BondBasis), "ACT/365F": ql.Actual365Fixed()}[dc_name]
    ql.Settings.instance().evaluationDate = d(settle)
    bond = ql.FixedRateBond(0, 100.0, sched, [coupon], coupon_dc)
    y = ql.BondFunctions.bondYield(bond, ql.BondPrice(clean, ql.BondPrice.Clean), icma, ql.Compounded, ql_freq,
                                   d(settle), 1e-15, 200)
    rate = ql.InterestRate(y, icma, ql.Compounded, ql_freq)
    mac = ql.BondFunctions.duration(bond, rate, ql.Duration.Macaulay, d(settle))
    mod = ql.BondFunctions.duration(bond, rate, ql.Duration.Modified, d(settle))
    cvx = ql.BondFunctions.convexity(bond, rate, d(settle))
    bpv = ql.BondFunctions.basisPointValue(bond, rate, d(settle))
    print(f"{label:<26} yield={y:.12f} macaulay={mac:.12f} modified={mod:.12f} convexity={cvx:.12f} bpv={bpv:.12f}")


print(f"QuantLib {ql.__version__}")
case("A 5% semi ICMA", "2024-03-15", "2034-03-15", 2, 0.05, "ICMA", "2026-06-10", 104.909080984206)
case("B 6.5% annual 30/360", "2023-01-31", "2033-01-31", 1, 0.065, "30/360", "2025-08-29", 96.539131679489)
case("C short front semi ICMA", "2024-04-01", "2026-03-15", 2, 0.05, "ICMA", "2024-06-01", 103.454122127417)
case("D long back qtr ACT/365F", "2024-01-15", "2027-02-28", 4, 0.04, "ACT/365F", "2025-05-05", 97.424228230356,
     rule=ql.DateGeneration.Forward, next_to_last="2026-10-15")
