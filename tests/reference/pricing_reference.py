"""Reference prices for BondPricerTest, computed independently with QuantLib-Python.

Run:  pip install QuantLib==1.44 && python tests/reference/pricing_reference.py
Output is recorded in tests/reference/pricing_reference.txt; BondPricerTest asserts these numbers.

Convention mapping: yield compounded at the coupon frequency (ql.Compounded, freq); time measured
with ActualActual(ISMA, schedule), i.e. coupon periods on the regular grid - the engine's stated
street convention. Coupon accrual uses the bond's own day counter.
"""
import QuantLib as ql


def d(iso):
    y, m, dd = map(int, iso.split("-"))
    return ql.Date(dd, m, y)


FREQ = {1: (ql.Annual, ql.Period(12, ql.Months)), 2: (ql.Semiannual, ql.Period(6, ql.Months)),
        4: (ql.Quarterly, ql.Period(3, ql.Months))}


def case(label, issue, mat, f, coupon, dc_name, settle, y, rule=ql.DateGeneration.Backward,
         first=None, next_to_last=None):
    ql_freq, tenor = FREQ[f]
    sched = ql.Schedule(d(issue), d(mat), tenor, ql.NullCalendar(), ql.Unadjusted, ql.Unadjusted, rule, False,
                        d(first) if first else ql.Date(), d(next_to_last) if next_to_last else ql.Date())
    icma = ql.ActualActual(ql.ActualActual.ISMA, sched)
    coupon_dc = {"ICMA": icma, "30/360": ql.Thirty360(ql.Thirty360.BondBasis), "ACT/365F": ql.Actual365Fixed()}[dc_name]
    ql.Settings.instance().evaluationDate = d(settle)
    bond = ql.FixedRateBond(0, 100.0, sched, [coupon], coupon_dc)
    dirty = bond.dirtyPrice(y, icma, ql.Compounded, ql_freq, d(settle))
    clean = bond.cleanPrice(y, icma, ql.Compounded, ql_freq, d(settle))
    accrued = ql.BondFunctions.accruedAmount(bond, d(settle))
    first_cf = bond.cashflows()[0].amount()
    print(f"{label:<28} dirty={dirty:.12f} clean={clean:.12f} accrued={accrued:.12f} firstCoupon={first_cf:.12f}")


print(f"QuantLib {ql.__version__}")
case("A 5% semi ICMA", "2024-03-15", "2034-03-15", 2, 0.05, "ICMA", "2026-06-10", 0.0425)
case("A' negative yield", "2024-03-15", "2034-03-15", 2, 0.05, "ICMA", "2026-06-10", -0.005)
case("B 6.5% annual 30/360", "2023-01-31", "2033-01-31", 1, 0.065, "30/360", "2025-08-29", 0.071)
case("C short front semi ICMA", "2024-04-01", "2026-03-15", 2, 0.05, "ICMA", "2024-06-01", 0.03)
case("D long back qtr ACT/365F", "2024-01-15", "2027-02-28", 4, 0.04, "ACT/365F", "2025-05-05", 0.055,
     rule=ql.DateGeneration.Forward, next_to_last="2026-10-15")
