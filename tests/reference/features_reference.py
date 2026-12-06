"""Reference values for amortization and yield to call (FeaturesReferenceTest), from QuantLib-Python.

Run:  pip install QuantLib==1.44 && python tests/reference/features_reference.py
Output is recorded in tests/reference/features_reference.txt.

Conventions as in pricing_reference.py: yield compounded at the coupon frequency, time measured with
ActualActual(ISMA, schedule); coupon accrual with the bond's own day counter (30/360 Bond Basis here).
E: amortizing bond as QuantLib AmortizingFixedRateBond with a per-period notional schedule.
F: yield to call = yield of the bond cut at the call date, redeeming at the call price (FixedRateBond
   with redemption = call price), solved from the full bond's clean price (same accrued).
"""
import QuantLib as ql


def d(iso):
    y, m, dd = map(int, iso.split("-"))
    return ql.Date(dd, m, y)


print(f"QuantLib {ql.__version__}")
dc = ql.Thirty360(ql.Thirty360.BondBasis)

# E: 6% semi-annual 30/360, 2025-01-15 to 2030-01-15, repays 25 on 2027-01-15 and 25 on 2028-01-15.
sched = ql.Schedule(d("2025-01-15"), d("2030-01-15"), ql.Period(6, ql.Months), ql.NullCalendar(), ql.Unadjusted,
                    ql.Unadjusted, ql.DateGeneration.Backward, False)
notionals = [100.0] * 4 + [75.0] * 2 + [50.0] * 4
settle = d("2026-06-10")
ql.Settings.instance().evaluationDate = settle
amort = ql.AmortizingFixedRateBond(0, notionals, sched, [0.06], dc)
icma = ql.ActualActual(ql.ActualActual.ISMA, sched)
y = 0.0525
dirty = amort.dirtyPrice(y, icma, ql.Compounded, ql.Semiannual, settle)
accrued = ql.BondFunctions.accruedAmount(amort, settle)
print(f"E amortizing  dirty={dirty:.12f} clean={dirty - accrued:.12f} accrued={accrued:.12f}")
settle2 = d("2027-10-01")
dirty2 = amort.dirtyPrice(y, icma, ql.Compounded, ql.Semiannual, settle2)
accrued2 = ql.BondFunctions.accruedAmount(amort, settle2)
# QuantLib quotes price and accrued per 100 of the notional outstanding at settlement (75 here); the
# engine quotes per 100 of original face, so scale by notional / 100.
scale = amort.notional(settle2) / 100.0
print(f"E2 after repay (per 100 original face, QuantLib x {scale}) dirty={dirty2 * scale:.12f} "
      f"clean={(dirty2 - accrued2) * scale:.12f} accrued={accrued2 * scale:.12f}")

# F: 8% semi-annual 30/360, 2024-03-15 to 2034-03-15, clean 104.0 on 2026-12-04, call 2029-03-15 at 101.
settle3 = d("2026-12-04")
ql.Settings.instance().evaluationDate = settle3
call_sched = ql.Schedule(d("2024-03-15"), d("2029-03-15"), ql.Period(6, ql.Months), ql.NullCalendar(),
                         ql.Unadjusted, ql.Unadjusted, ql.DateGeneration.Backward, False)
to_call = ql.FixedRateBond(0, 100.0, call_sched, [0.08], dc, ql.Unadjusted, 101.0)
icma_c = ql.ActualActual(ql.ActualActual.ISMA, call_sched)
ytc = ql.BondFunctions.bondYield(to_call, ql.BondPrice(104.0, ql.BondPrice.Clean), icma_c, ql.Compounded,
                                 ql.Semiannual, settle3, 1e-14, 200)
print(f"F yield to call 2029-03-15 @101 from clean 104.0: ytc={ytc:.12f}")
