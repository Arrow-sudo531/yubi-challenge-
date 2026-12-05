package com.yubi.bond.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import java.time.LocalDate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/** Invariants of every generated schedule, over random valid term sheets (fixed seed). */
class SchedulePropertiesTest {

    static final String SEED = "20261206";

    @Property(tries = 3000, seed = SEED)
    void scheduleInvariants(@ForAll @IntRange(min = 0, max = 18000) int issueOffset,
                            @ForAll @IntRange(min = 1, max = 365 * 40) int termDays,
                            @ForAll Frequency frequency,
                            @ForAll("stubs") StubType stub,
                            @ForAll boolean eom,
                            @ForAll("conventions") BusinessDayConvention bdc) {
        LocalDate issue = LocalDate.of(1990, 1, 1).plusDays(issueOffset);
        LocalDate maturity = issue.plusDays(termDays);
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();
        Schedule s = ScheduleGenerator.generate(
                new ScheduleRule(issue, maturity, frequency, stub, eom, bdc, false), cal);

        // Covers exactly [issue, maturity], contiguous (also checked by the Schedule constructor).
        assertEquals(issue, s.startDate());
        assertEquals(maturity, s.endDate());

        double regular = 1.0 / frequency.perYear();
        int stubs = 0;
        for (CouponPeriod p : s.periods()) {
            assertTrue(p.accrualEnd().isAfter(p.accrualStart()));
            if (bdc != BusinessDayConvention.UNADJUSTED) {
                assertTrue(cal.isBusinessDay(p.paymentDate()), "payment on a business day");
            }
            double yf = DayCount.ACT_ACT_ICMA.yearFraction(p.accrualStart(), p.accrualEnd(), s.icmaReference());
            switch (p.kind()) {
                case REGULAR -> assertEquals(regular, yf, 1e-15, "regular period = 1/f");
                case SHORT_STUB -> {
                    stubs++;
                    assertTrue(yf > 0 && yf < regular, "short stub shorter than a period: " + yf);
                }
                case LONG_STUB -> {
                    stubs++;
                    assertTrue(yf > regular && yf < 2 * regular, "long stub between 1 and 2 periods: " + yf);
                }
            }
        }
        assertTrue(stubs <= 1, "at most one stub");
        // A stub sits at the requested end.
        if (stubs == 1) {
            int stubIndex = stub.rollsBackward() ? 0 : s.periods().size() - 1;
            assertFalse(s.periods().get(stubIndex).kind() == CouponPeriod.Kind.REGULAR, "stub at the right end");
        }
        // Total ICMA fraction equals the term measured on the regular grid.
        double total = DayCount.ACT_ACT_ICMA.yearFraction(issue, maturity, s.icmaReference());
        double sum = s.periods().stream().mapToDouble(p ->
                DayCount.ACT_ACT_ICMA.yearFraction(p.accrualStart(), p.accrualEnd(), s.icmaReference())).sum();
        assertEquals(total, sum, 1e-9);
    }

    /** Generation is a pure function: the same rule always gives an equal schedule. */
    @Property(tries = 500, seed = SEED)
    void deterministic(@ForAll @IntRange(min = 0, max = 18000) int issueOffset,
                       @ForAll @IntRange(min = 1, max = 365 * 30) int termDays,
                       @ForAll Frequency frequency, @ForAll("stubs") StubType stub, @ForAll boolean eom) {
        LocalDate issue = LocalDate.of(1990, 1, 1).plusDays(issueOffset);
        ScheduleRule rule = new ScheduleRule(issue, issue.plusDays(termDays), frequency, stub, eom,
                BusinessDayConvention.MODIFIED_FOLLOWING, false);
        assertEquals(ScheduleGenerator.generate(rule, HolidayCalendar.weekendsOnly()),
                ScheduleGenerator.generate(rule, HolidayCalendar.weekendsOnly()));
    }

    @Provide
    Arbitrary<StubType> stubs() {
        // NONE is excluded: most random terms are irregular and NONE correctly rejects them (unit-tested).
        return Arbitraries.of(StubType.SHORT_FRONT, StubType.LONG_FRONT, StubType.SHORT_BACK, StubType.LONG_BACK);
    }

    @Provide
    Arbitrary<BusinessDayConvention> conventions() {
        return Arbitraries.of(BusinessDayConvention.values());
    }
}
