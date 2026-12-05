"""Reference curve for CurveTest, bootstrapped independently with QuantLib-Python.

Run:  pip install QuantLib==1.44 && python tests/reference/curve_reference.py
Output is recorded in tests/reference/curve_reference.txt.

QuantLib setup mirroring the engine: PiecewiseLogLinearDiscount (log-linear DF interpolation),
Actual365Fixed time basis, extrapolation enabled (log-linear = flat forward); deposits start on the
reference date (0 fixing days, NullCalendar, ACT/360); par bonds issued on the reference date,
semi-annual 30/360 Bond Basis, unadjusted, clean price 100.
Z-spread: BondFunctions.zSpread with continuous compounding, ACT/365F.
"""
import QuantLib as ql


def d(iso):
    y, m, dd = map(int, iso.split("-"))
    return ql.Date(dd, m, y)


ref = d("2025-01-15")
ql.Settings.instance().evaluationDate = ref
helpers = []
for months, rate in [(3, 0.0400), (6, 0.0410)]:
    helpers.append(ql.DepositRateHelper(ql.QuoteHandle(ql.SimpleQuote(rate)), ql.Period(months, ql.Months), 0,
                                        ql.NullCalendar(), ql.Unadjusted, False, ql.Actual360()))
for years, coupon in [(1, 0.0420), (2, 0.0400), (3, 0.0390), (5, 0.0395), (7, 0.0410), (10, 0.0430)]:
    sched = ql.Schedule(ref, ref + ql.Period(years, ql.Years), ql.Period(6, ql.Months), ql.NullCalendar(),
                        ql.Unadjusted, ql.Unadjusted, ql.DateGeneration.Backward, False)
    helpers.append(ql.FixedRateBondHelper(ql.QuoteHandle(ql.SimpleQuote(100.0)), 0, 100.0, sched, [coupon],
                                          ql.Thirty360(ql.Thirty360.BondBasis), ql.Unadjusted, 100.0, ref))
curve = ql.PiecewiseLogLinearDiscount(ref, helpers, ql.Actual365Fixed())
curve.enableExtrapolation()

print(f"QuantLib {ql.__version__}")
for iso_date in ["2025-04-15", "2025-07-15", "2026-01-15", "2027-01-15", "2028-01-15", "2030-01-15",
                 "2032-01-15", "2035-01-15", "2025-02-15", "2026-07-31", "2031-06-30", "2037-01-15", "2045-01-15"]:
    print(f"df {iso_date} {curve.discount(d(iso_date)):.15f}")

# Z-spread of an off-curve bond: 5% semi ICMA, 2023-06-01 -> 2032-06-01, settle on the reference date.
sched = ql.Schedule(d("2023-06-01"), d("2032-06-01"), ql.Period(6, ql.Months), ql.NullCalendar(), ql.Unadjusted,
                    ql.Unadjusted, ql.DateGeneration.Backward, False)
bond = ql.FixedRateBond(0, 100.0, sched, [0.05], ql.ActualActual(ql.ActualActual.ISMA, sched))
handle = ql.YieldTermStructureHandle(curve)
bond.setPricingEngine(ql.DiscountingBondEngine(handle))
print(f"curveDirty {bond.dirtyPrice():.12f}")
z = ql.BondFunctions.zSpread(bond, ql.BondPrice(98.5, ql.BondPrice.Clean), curve, ql.Actual365Fixed(), ql.Continuous,
                             ql.Annual, ref, 1e-15, 200, 0.0)
print(f"zspread clean=98.5 {z:.12f}")
