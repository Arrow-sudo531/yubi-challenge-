package com.yubi.bond.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.instrument.DatedAmount;
import com.yubi.bond.risk.YieldSolver;
import com.yubi.bond.schedule.CouponPeriod;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Scale;
import org.junit.jupiter.api.Test;

/**
 * Amortization and call/put workouts, checked against an independent construction: a portfolio of
 * bullet bonds, whose pricing is already verified against QuantLib.
 *
 * <ul>
 *   <li>An amortizing bond is the sum of bullet "tranches": one maturing on each repayment date with
 *       face equal to the repayment, plus one maturing at maturity with the remaining face. Price and
 *       accrued must match the weighted sum at every yield.</li>
 *   <li>A call (or put) on coupon date d at price K is, for workout purposes, a bullet bond maturing on
 *       d with redemption K; the yield to call solved from the bond's price must reproduce that price.</li>
 * </ul>
 */
class AmortizationCallPutPropertiesTest {

    static final String SEED = PricingInvariantsTest.SEED;
    static final LocalDate BASE = LocalDate.of(2000, 1, 1);
    static final HolidayCalendar CAL = HolidayCalendar.weekendsOnly();

    static ScheduleRule rule(LocalDate issue, LocalDate maturity, Frequency f) {
        return new ScheduleRule(issue, maturity, f, StubType.NONE, false, BusinessDayConvention.UNADJUSTED, false);
    }

    /**
     * Regular unadjusted schedule with day-of-month <= 28: every coupon date then falls on the same day,
     * so a tranche maturing on any coupon date has the same regular schedule (no month-end clipping),
     * and every 30/360 period is exactly 1/f.
     */
    static LocalDate issue(int offset, boolean thirty360) {
        LocalDate d = BASE.plusDays(offset);
        return d.getDayOfMonth() > 28 ? d.withDayOfMonth(28) : d;
    }

    @Property(tries = 1500, seed = SEED)
    void amortizingBondEqualsPortfolioOfBullets(@ForAll @IntRange(min = 0, max = 6000) int issueOffset,
                                                @ForAll @IntRange(min = 2, max = 30) int years,
                                                @ForAll Frequency f,
                                                @ForAll @Scale(6) @DoubleRange(min = 0.0, max = 0.15) double coupon,
                                                @ForAll boolean thirty360,
                                                @ForAll @Scale(6) @DoubleRange(min = -0.01, max = 0.15) double y,
                                                @ForAll long scheduleSeed,
                                                @ForAll @Scale(4) @DoubleRange(min = 0.0, max = 0.999) double settleAt) {
        LocalDate issue = issue(issueOffset, thirty360);
        LocalDate maturity = issue.plusYears(years);
        DayCount dc = thirty360 ? DayCount.THIRTY_360_BOND_BASIS : DayCount.ACT_ACT_ICMA;
        Bond bullet = Bond.create("B", coupon, 100.0, dc, rule(issue, maturity, f), CAL);
        List<CouponPeriod> periods = bullet.schedule().periods();

        // Random repayments on random coupon dates before maturity, summing to less than 100.
        Random rnd = new Random(scheduleSeed);
        List<DatedAmount> amort = new ArrayList<>();
        double left = 100.0;
        for (int i = 0; i < periods.size() - 1; i++) {
            if (rnd.nextInt(4) == 0) {
                double a = Math.floor(rnd.nextDouble() * Math.min(left - 1.0, 30.0) * 4.0) / 4.0;
                if (a > 0.0) {
                    amort.add(new DatedAmount(periods.get(i).accrualEnd(), a));
                    left -= a;
                }
            }
        }
        Bond amortizing = Bond.create("A", coupon, 100.0, dc, rule(issue, maturity, f), CAL, amort, List.of(),
                List.of());
        long days = java.time.temporal.ChronoUnit.DAYS.between(issue, maturity);
        LocalDate settle = issue.plusDays((long) (settleAt * days));
        if (!settle.isBefore(maturity)) {
            return;
        }
        SettledBond sb = BondPricer.settle(amortizing, settle);

        double dirty = 0.0;
        double accrued = 0.0;
        double remaining = 100.0;
        for (DatedAmount a : amort) {
            remaining -= a.amount();
            if (a.date().isAfter(settle)) {
                SettledBond t = BondPricer.settle(Bond.create("T", coupon, 100.0, dc, rule(issue, a.date(), f), CAL),
                        settle);
                dirty += a.amount() / 100.0 * BondPricer.dirtyPrice(t, y);
                accrued += a.amount() / 100.0 * t.accruedInterest();
            }
        }
        SettledBond last = BondPricer.settle(bullet, settle);
        dirty += remaining / 100.0 * BondPricer.dirtyPrice(last, y);
        accrued += remaining / 100.0 * last.accruedInterest();

        assertEquals(accrued, sb.accruedInterest(), 1e-10, sb.toString());
        assertEquals(dirty, BondPricer.dirtyPrice(sb, y), 1e-9 * Math.max(1.0, dirty / 100.0), sb.toString());
    }

    @Property(tries = 1500, seed = SEED)
    void workoutToExerciseDateIsABulletRedeemingAtTheExercisePrice(
            @ForAll @IntRange(min = 0, max = 6000) int issueOffset,
            @ForAll @IntRange(min = 2, max = 30) int years,
            @ForAll Frequency f,
            @ForAll @Scale(6) @DoubleRange(min = 0.0, max = 0.15) double coupon,
            @ForAll boolean thirty360,
            @ForAll @Scale(6) @DoubleRange(min = 0.0, max = 0.12) double y,
            @ForAll @Scale(2) @DoubleRange(min = 95.0, max = 110.0) double exercisePrice,
            @ForAll @Scale(4) @DoubleRange(min = 0.0, max = 0.999) double settleAt,
            @ForAll @Scale(4) @DoubleRange(min = 0.0, max = 0.999) double exerciseAt) {
        LocalDate issue = issue(issueOffset, thirty360);
        LocalDate maturity = issue.plusYears(years);
        DayCount dc = thirty360 ? DayCount.THIRTY_360_BOND_BASIS : DayCount.ACT_ACT_ICMA;
        Bond probe = Bond.create("P", coupon, 100.0, dc, rule(issue, maturity, f), CAL);
        List<CouponPeriod> periods = probe.schedule().periods();
        LocalDate settle = periods.get((int) (settleAt * (periods.size() - 1))).accrualStart()
                .plusDays((long) (settleAt * 17));
        List<LocalDate> candidates = new ArrayList<>();
        for (int i = 0; i < periods.size() - 1; i++) {
            if (periods.get(i).accrualEnd().isAfter(settle)) {
                candidates.add(periods.get(i).accrualEnd());
            }
        }
        if (candidates.isEmpty() || !settle.isBefore(maturity)) {
            return;
        }
        LocalDate d = candidates.get((int) (exerciseAt * candidates.size()));
        DatedAmount call = new DatedAmount(d, exercisePrice);
        Bond callable = Bond.create("C", coupon, 100.0, dc, rule(issue, maturity, f), CAL, List.of(), List.of(call),
                List.of());
        SettledBond sb = BondPricer.settle(callable, settle);
        SettledBond toCall = BondPricer.toExercise(sb, call);

        SettledBond reference = BondPricer.settle(
                Bond.create("R", coupon, exercisePrice, dc, rule(issue, d, f), CAL), settle);
        double p = BondPricer.dirtyPrice(reference, y);
        assertEquals(p, BondPricer.dirtyPrice(toCall, y), 1e-9 * Math.max(1.0, p / 100.0), toCall.toString());
        assertEquals(reference.accruedInterest(), toCall.accruedInterest(), 1e-12);
        // Yield to call solved from that price returns y.
        double solved = YieldSolver.solveFromDirty(toCall, p).yield();
        assertEquals(y, solved, 1e-8);
    }

    @Test
    void amortizedCouponsAccrueOnOutstandingFace() {
        LocalDate issue = LocalDate.of(2025, 1, 15);
        Bond b = Bond.create("A", 0.08, 100.0, DayCount.THIRTY_360_BOND_BASIS,
                rule(issue, LocalDate.of(2027, 1, 15), Frequency.SEMI_ANNUAL), CAL,
                List.of(new DatedAmount(LocalDate.of(2025, 7, 15), 25.0), new DatedAmount(LocalDate.of(2026, 7, 15), 50.0)),
                List.of(), List.of());
        List<CashFlow> flows = BondPricer.allCashFlows(b);
        // coupon 4 on 100, repay 25, coupon 3 on 75, coupon 3 on 75, repay 50, coupon 1 on 25, final 25
        assertEquals(List.of(4.0, 25.0, 3.0, 3.0, 50.0, 1.0, 25.0),
                flows.stream().map(CashFlow::amount).map(a -> Math.round(a * 1e9) / 1e9).toList());
        assertEquals(List.of(CashFlow.Type.COUPON, CashFlow.Type.AMORTIZATION, CashFlow.Type.COUPON,
                CashFlow.Type.COUPON, CashFlow.Type.AMORTIZATION, CashFlow.Type.COUPON, CashFlow.Type.REDEMPTION),
                flows.stream().map(CashFlow::type).toList());
        // accrued after the first repayment: 75 * 8% * 3 months (30/360)
        assertEquals(1.5, BondPricer.settle(b, LocalDate.of(2025, 10, 15)).accruedInterest(), 1e-12);
        // total principal is exactly 100
        assertEquals(100.0, flows.stream().filter(c -> c.type() != CashFlow.Type.COUPON)
                .mapToDouble(CashFlow::amount).sum(), 1e-12);
    }

    @Test
    void invalidAmortizationAndExerciseSchedulesAreRejected() {
        ScheduleRule r = rule(LocalDate.of(2025, 1, 15), LocalDate.of(2030, 1, 15), Frequency.SEMI_ANNUAL);
        DayCount dc = DayCount.THIRTY_360_BOND_BASIS;
        List<List<DatedAmount>> badAmort = List.of(
                List.of(new DatedAmount(LocalDate.of(2026, 3, 1), 10.0)),       // not a coupon date
                List.of(new DatedAmount(LocalDate.of(2030, 1, 15), 10.0)),      // maturity itself
                List.of(new DatedAmount(LocalDate.of(2026, 1, 15), 60.0), new DatedAmount(LocalDate.of(2027, 1, 15), 40.0)),
                List.of(new DatedAmount(LocalDate.of(2027, 1, 15), 10.0), new DatedAmount(LocalDate.of(2026, 1, 15), 10.0)),
                List.of(new DatedAmount(LocalDate.of(2026, 1, 15), -5.0)));
        for (List<DatedAmount> a : badAmort) {
            assertThrows(IllegalArgumentException.class,
                    () -> Bond.create("X", 0.05, 100.0, dc, r, CAL, a, List.of(), List.of()), a.toString());
        }
        assertThrows(IllegalArgumentException.class, () -> Bond.create("X", 0.05, 100.0, dc, r, CAL, List.of(),
                List.of(new DatedAmount(LocalDate.of(2027, 1, 15), 0.0)), List.of()));
        assertThrows(IllegalArgumentException.class, () -> Bond.create("X", 0.05, 100.0, dc, r, CAL, List.of(),
                List.of(), List.of(new DatedAmount(LocalDate.of(2027, 2, 15), 100.0))));
        SettledBond sb = BondPricer.settle(Bond.create("X", 0.05, 100.0, dc, r, CAL), LocalDate.of(2027, 3, 1));
        assertThrows(IllegalArgumentException.class,
                () -> BondPricer.toExercise(sb, new DatedAmount(LocalDate.of(2027, 1, 15), 100.0)));
        assertTrue(BondPricer.toExercise(sb, new DatedAmount(LocalDate.of(2028, 1, 15), 100.0)).cashFlows().size() > 1);
    }
}
