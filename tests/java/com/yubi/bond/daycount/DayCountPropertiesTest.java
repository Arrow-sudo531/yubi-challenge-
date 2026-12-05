package com.yubi.bond.daycount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

/**
 * Property-based tests over random valid dates. The seed is fixed (and jqwik prints it on
 * failure) so every run checks the same cases and any failure can be replayed.
 */
class DayCountPropertiesTest {

    static final String SEED = "20261206";
    private static final LocalDate BASE = LocalDate.of(1990, 1, 1);

    private static LocalDate day(int offset) {
        return BASE.plusDays(offset);
    }

    /** Actual-day conventions are additive: yf(a,c) = yf(a,b) + yf(b,c). */
    @Property(tries = 2000, seed = SEED)
    void actualConventionsAreAdditive(@ForAll @IntRange(min = 0, max = 20000) int a,
                                      @ForAll @IntRange(min = 0, max = 4000) int ab,
                                      @ForAll @IntRange(min = 0, max = 4000) int bc) {
        LocalDate x = day(a), y = day(a + ab), z = day(a + ab + bc);
        for (DayCount dc : new DayCount[] {DayCount.ACT_360, DayCount.ACT_365F}) {
            assertEquals(dc.yearFraction(x, z), dc.yearFraction(x, y) + dc.yearFraction(y, z), 1e-12);
        }
    }

    /** ICMA is additive across any split point, including splits that cross notional coupon dates. */
    @Property(tries = 2000, seed = SEED)
    void icmaIsAdditive(@ForAll @IntRange(min = 0, max = 20000) int anchorOffset,
                        @ForAll("frequencies") int frequency,
                        @ForAll boolean eom,
                        @ForAll @IntRange(min = -3000, max = 3000) int a,
                        @ForAll @IntRange(min = 0, max = 1500) int ab,
                        @ForAll @IntRange(min = 0, max = 1500) int bc) {
        LocalDate anchor = day(anchorOffset);
        IcmaReference ref = new IcmaReference(anchor, frequency, eom);
        LocalDate x = anchor.plusDays(a), y = x.plusDays(ab), z = y.plusDays(bc);
        DayCount dc = DayCount.ACT_ACT_ICMA;
        assertEquals(dc.yearFraction(x, z, ref), dc.yearFraction(x, y, ref) + dc.yearFraction(y, z, ref), 1e-12);
    }

    /** Every notional coupon period has year fraction exactly 1/frequency. */
    @Property(tries = 2000, seed = SEED)
    void regularIcmaPeriodIsOneOverFrequency(@ForAll @IntRange(min = 0, max = 20000) int anchorOffset,
                                             @ForAll("frequencies") int frequency,
                                             @ForAll boolean eom,
                                             @ForAll @IntRange(min = -200, max = 200) int k) {
        IcmaReference ref = new IcmaReference(day(anchorOffset), frequency, eom);
        double yf = DayCount.ACT_ACT_ICMA.yearFraction(ref.notionalDate(k), ref.notionalDate(k + 1), ref);
        assertEquals(1.0 / frequency, yf, 1e-15);
    }

    /** Year fractions are non-negative and zero for an empty period. */
    @Property(tries = 2000, seed = SEED)
    void nonNegativeAndZeroOnEmptyPeriod(@ForAll @IntRange(min = 0, max = 20000) int a,
                                         @ForAll @IntRange(min = 0, max = 4000) int len) {
        IcmaReference ref = new IcmaReference(day(a), 2, false);
        for (DayCount dc : DayCount.values()) {
            assertTrue(dc.yearFraction(day(a), day(a + len), ref) >= 0.0, dc.name());
            assertEquals(0.0, dc.yearFraction(day(a), day(a), ref), dc.name());
        }
    }

    @net.jqwik.api.Provide
    net.jqwik.api.Arbitrary<Integer> frequencies() {
        return net.jqwik.api.Arbitraries.of(1, 2, 4, 12);
    }

    /**
     * The O(1) {@link IcmaReference#periodsBetween} equals the definition summed period by period
     * (the original O(n) implementation, kept here as the reference), for spans up to 50 years.
     */
    @Property(tries = 3000, seed = SEED)
    void icmaClosedFormMatchesPeriodByPeriodSum(@ForAll @IntRange(min = 0, max = 20000) int anchorOffset,
                                                @ForAll("frequencies") int frequency,
                                                @ForAll boolean eom,
                                                @ForAll @IntRange(min = -6000, max = 6000) int a,
                                                @ForAll @IntRange(min = 0, max = 18300) int len) {
        IcmaReference ref = new IcmaReference(day(anchorOffset), frequency, eom);
        LocalDate start = day(anchorOffset + a);
        LocalDate end = start.plusDays(len);
        double expected = 0.0;
        int k = ref.indexAtOrBefore(start);
        for (LocalDate ps = ref.notionalDate(k); ps.isBefore(end); ps = ref.notionalDate(++k)) {
            LocalDate pe = ref.notionalDate(k + 1);
            LocalDate os = start.isAfter(ps) ? start : ps;
            LocalDate oe = end.isBefore(pe) ? end : pe;
            expected += (double) java.time.temporal.ChronoUnit.DAYS.between(os, oe)
                    / java.time.temporal.ChronoUnit.DAYS.between(ps, pe);
        }
        double actual = ref.periodsBetween(start, end);
        assertEquals(expected, actual, 1e-12 * Math.max(1.0, expected));
        assertEquals(actual / frequency, DayCount.ACT_ACT_ICMA.yearFraction(start, end, ref), 0.0);
        if (len > 0 && ref.notionalDate(ref.indexAtOrBefore(start)).equals(start)
                && ref.notionalDate(ref.indexAtOrBefore(end)).equals(end)) {
            assertEquals(Math.rint(actual), actual, 0.0, "whole periods must be an exact integer");
        }
    }
}
