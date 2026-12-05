package com.yubi.bond.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.schedule.CouponPeriod;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Scale;

/**
 * Section 6 pricing invariants, checked on random valid bonds with a fixed seed (jqwik prints it
 * with every run and on failure).
 */
class PricingInvariantsTest {

    static final String SEED = "20261206";
    static final LocalDate BASE = LocalDate.of(1995, 1, 1);

    /**
     * A regular, unadjusted bond redeeming at 100, with coupon = yield, prices at par on a coupon date.
     * Day counts: ICMA (any day of month) and 30/360 with day-of-month <= 28, where a regular period is
     * exactly 1/f under both. Tolerance 1e-9 per 100 face.
     */
    @Property(tries = 3000, seed = SEED)
    void parOnCouponDate(@ForAll @IntRange(min = 0, max = 10000) int issueOffset,
                         @ForAll @IntRange(min = 1, max = 40) int years,
                         @ForAll Frequency f,
                         @ForAll @Scale(8) @DoubleRange(min = 0.0, max = 0.20) double coupon,
                         @ForAll boolean thirty360,
                         @ForAll @IntRange(min = 0, max = 479) int couponIndex) {
        LocalDate issue = BASE.plusDays(issueOffset);
        if (thirty360 && issue.getDayOfMonth() > 28) {
            issue = issue.withDayOfMonth(28);
        }
        DayCount dc = thirty360 ? DayCount.THIRTY_360_BOND_BASIS : DayCount.ACT_ACT_ICMA;
        Bond b = Bond.create("P", coupon, 100.0, dc, new ScheduleRule(issue, issue.plusYears(years), f,
                StubType.NONE, false, BusinessDayConvention.UNADJUSTED, false), HolidayCalendar.weekendsOnly());
        int n = b.schedule().periods().size();
        LocalDate settle = b.schedule().periods().get(couponIndex % n).accrualStart();
        SettledBond sb = BondPricer.settle(b, settle);
        assertEquals(0.0, sb.accruedInterest(), "accrued on coupon date");
        assertEquals(100.0, BondPricer.cleanPrice(sb, coupon), 1e-9);
        assertEquals(100.0, BondPricer.dirtyPrice(sb, coupon), 1e-9);
    }

    /** Accrued interest is zero on every coupon date, for every day count, stub type and EOM setting. */
    @Property(tries = 2000, seed = SEED)
    void accruedZeroOnCouponDates(@ForAll("bonds") Bond b) {
        for (CouponPeriod p : b.schedule().periods()) {
            assertEquals(0.0, BondPricer.settle(b, p.accrualStart()).accruedInterest(), p.toString());
        }
    }

    /** dirty = clean + accrued at any settlement date and yield. */
    @Property(tries = 3000, seed = SEED)
    void dirtyEqualsCleanPlusAccrued(@ForAll("bonds") Bond b,
                                     @ForAll @Scale(8) @DoubleRange(min = 0.0, max = 1.0, maxIncluded = false) double where,
                                     @ForAll @Scale(8) @DoubleRange(min = -0.05, max = 0.5) double y) {
        SettledBond sb = BondPricer.settle(b, settlementInside(b, where));
        double dirty = BondPricer.dirtyPrice(sb, y);
        assertEquals(dirty, BondPricer.cleanPrice(sb, y) + sb.accruedInterest(), 1e-12 * Math.max(1.0, dirty));
        assertTrue(sb.accruedInterest() >= 0.0);
    }

    /** With positive future cash flows, price strictly decreases as yield rises. */
    @Property(tries = 3000, seed = SEED)
    void priceStrictlyDecreasingInYield(@ForAll("bonds") Bond b,
                                        @ForAll @Scale(8) @DoubleRange(min = 0.0, max = 1.0, maxIncluded = false) double where,
                                        @ForAll @Scale(8) @DoubleRange(min = -0.10, max = 0.60) double y1,
                                        @ForAll @Scale(8) @DoubleRange(min = 1e-6, max = 0.20) double gap) {
        SettledBond sb = BondPricer.settle(b, settlementInside(b, where));
        assertTrue(BondPricer.dirtyPrice(sb, y1) > BondPricer.dirtyPrice(sb, y1 + gap),
                "P(" + y1 + ") must exceed P(" + (y1 + gap) + ")");
    }

    /** A settlement date in [issue, maturity), placed at fraction {@code where} of the term. */
    static LocalDate settlementInside(Bond b, double where) {
        LocalDate start = b.schedule().startDate();
        long days = b.schedule().endDate().toEpochDay() - start.toEpochDay();
        return start.plusDays((long) Math.floor(where * days));
    }

    /** Random valid bonds: all day counts, frequencies, stub types, EOM, zero and positive coupons. */
    @Provide
    Arbitrary<Bond> bonds() {
        Arbitrary<Integer> issueOffset = Arbitraries.integers().between(0, 10000);
        Arbitrary<Integer> termDays = Arbitraries.integers().between(20, 365 * 35);
        Arbitrary<Frequency> freq = Arbitraries.of(Frequency.values());
        Arbitrary<StubType> stub = Arbitraries.of(StubType.SHORT_FRONT, StubType.LONG_FRONT,
                StubType.SHORT_BACK, StubType.LONG_BACK);
        Arbitrary<Double> coupon = Arbitraries.oneOf(Arbitraries.just(0.0),
                Arbitraries.doubles().between(0.0001, 0.20).ofScale(6));
        Arbitrary<DayCount> dc = Arbitraries.of(DayCount.values());
        Arbitrary<Boolean> eom = Arbitraries.of(true, false);
        return net.jqwik.api.Combinators.combine(issueOffset, termDays, freq, stub, coupon, dc, eom)
                .as((io, td, f, st, c, d, e) -> {
                    LocalDate issue = BASE.plusDays(io);
                    return Bond.create("R", c, 100.0, d, new ScheduleRule(issue, issue.plusDays(td), f, st, e,
                            BusinessDayConvention.FOLLOWING, false), HolidayCalendar.weekendsOnly());
                });
    }
}
