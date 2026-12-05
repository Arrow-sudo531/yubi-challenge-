package com.yubi.bond.daycount;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Expected values are worked by hand from the definitions cited in {@link DayCount} and
 * cross-checked against QuantLib (script: tests/reference/daycount_reference.py).
 * They were never adjusted to make a test pass.
 */
class DayCountTest {

    private static final double EXACT = 1e-15;

    private static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    @Nested
    class Thirty360BondBasis {

        // start, end, expected day count. Comment = which rule is exercised.
        @ParameterizedTest(name = "{0} -> {1} = {2} days")
        @CsvSource({
            "2023-03-15, 2024-03-15, 360",  // one full year
            "2024-01-31, 2024-02-28, 28",   // D1=31 -> 30; end of Feb is NOT adjusted under Bond Basis
            "2024-01-31, 2024-02-29, 29",   // leap-year end of Feb, still not adjusted
            "2024-01-31, 2024-03-31, 60",   // D1=31 -> 30, then D2=31 -> 30
            "2024-01-30, 2024-03-31, 60",   // D1=30, so D2=31 -> 30
            "2024-01-29, 2024-03-31, 62",   // D1=29, so D2=31 stays 31 (Bond Basis, not 30E/360)
            "2023-02-28, 2023-03-31, 33",   // D1=28 (end of Feb), D2=31 stays 31
            "2024-02-29, 2024-08-31, 182",  // starts on a leap day
            "2024-05-31, 2024-05-31, 0",    // empty period
        })
        void dayCounts(String start, String end, long expected) {
            assertEquals(expected, DayCount.THIRTY_360_BOND_BASIS.dayCount(d(start), d(end)));
            assertEquals(expected / 360.0, DayCount.THIRTY_360_BOND_BASIS.yearFraction(d(start), d(end)), EXACT);
        }
    }

    @Nested
    class Actual {

        @Test
        void act360CountsActualDaysOver360() {
            assertEquals(366 / 360.0, DayCount.ACT_360.yearFraction(d("2024-01-01"), d("2025-01-01")), EXACT);
            assertEquals(182 / 360.0, DayCount.ACT_360.yearFraction(d("2024-01-01"), d("2024-07-01")), EXACT);
        }

        @Test
        void act365FixedUses365EvenInLeapYears() {
            assertEquals(1.0, DayCount.ACT_365F.yearFraction(d("2023-01-01"), d("2024-01-01")), EXACT);
            assertEquals(366 / 365.0, DayCount.ACT_365F.yearFraction(d("2024-01-01"), d("2025-01-01")), EXACT);
        }

        @Test
        void leapDayIsCounted() {
            assertEquals(2, DayCount.ACT_365F.dayCount(d("2024-02-28"), d("2024-03-01")));
            assertEquals(1, DayCount.ACT_365F.dayCount(d("2023-02-28"), d("2023-03-01")));
        }
    }

    @Nested
    class ActActIcma {

        @Test
        void regularSemiAnnualPeriodIsExactlyHalf() {
            IcmaReference ref = new IcmaReference(d("2004-05-01"), 2, false);
            assertEquals(0.5, DayCount.ACT_ACT_ICMA.yearFraction(d("2003-11-01"), d("2004-05-01"), ref), EXACT);
        }

        @Test
        void partialRegularPeriodUsesThatPeriodsLength() {
            // 1 Nov 2003 - 1 May 2004 has 182 days.
            IcmaReference ref = new IcmaReference(d("2004-05-01"), 2, false);
            assertEquals(9.0 / (2 * 182), DayCount.ACT_ACT_ICMA.yearFraction(d("2003-11-01"), d("2003-11-10"), ref), EXACT);
        }

        @Test
        void shortFirstPeriodIsdaMemoExample() {
            // ISDA 1998 memo: issued 1 Feb 1999, first coupon 1 Jul 1999, annual.
            // Notional period 1 Jul 1998 - 1 Jul 1999 = 365 days; accrual = 150 days.
            IcmaReference ref = new IcmaReference(d("1999-07-01"), 1, false);
            assertEquals(150.0 / 365, DayCount.ACT_ACT_ICMA.yearFraction(d("1999-02-01"), d("1999-07-01"), ref), EXACT);
        }

        @Test
        void longFirstPeriodAnnualIsdaMemoExample() {
            // ISDA 1998 memo: issued 15 Aug 2002, first coupon 15 Jul 2003, annual.
            // Lies inside one notional period 15 Jul 2002 - 15 Jul 2003 (365 days); accrual = 334 days.
            IcmaReference ref = new IcmaReference(d("2003-07-15"), 1, false);
            assertEquals(334.0 / 365, DayCount.ACT_ACT_ICMA.yearFraction(d("2002-08-15"), d("2003-07-15"), ref), EXACT);
        }

        @Test
        void longFirstPeriodSpanningTwoNotionalPeriods() {
            // Semi-annual: notional 15 Jul 2002 - 15 Jan 2003 (184 days), 15 Jan 2003 - 15 Jul 2003 (181 days).
            // Accrual 15 Aug 2002 - 15 Jul 2003 = 153/(2*184) + 181/(2*181).
            IcmaReference ref = new IcmaReference(d("2003-07-15"), 2, false);
            double expected = 153.0 / (2 * 184) + 0.5;
            assertEquals(expected, DayCount.ACT_ACT_ICMA.yearFraction(d("2002-08-15"), d("2003-07-15"), ref), 1e-15);
        }

        @Test
        void endOfMonthRuleKeepsNotionalDatesOnMonthEnd() {
            IcmaReference ref = new IcmaReference(d("2024-12-31"), 2, true);
            assertEquals(d("2024-06-30"), ref.notionalDate(-1));
            assertEquals(d("2023-12-31"), ref.notionalDate(-2));
            assertEquals(0.5, DayCount.ACT_ACT_ICMA.yearFraction(d("2024-06-30"), d("2024-12-31"), ref), EXACT);
        }

        @Test
        void notionalDatesDoNotDriftWithoutEom() {
            // Computed from the anchor each time: 31 Aug 2024 - 9 months = 30 Nov 2023,
            // not 29 Nov (which stepping through 29 Feb 2024 would give).
            IcmaReference ref = new IcmaReference(d("2024-08-31"), 4, false);
            assertEquals(d("2024-05-31"), ref.notionalDate(-1));
            assertEquals(d("2024-02-29"), ref.notionalDate(-2));
            assertEquals(d("2023-11-30"), ref.notionalDate(-3));
        }

        @Test
        void requiresReferencePeriod() {
            assertThrows(IllegalArgumentException.class,
                    () -> DayCount.ACT_ACT_ICMA.yearFraction(d("2024-01-01"), d("2024-07-01")));
        }

        @Test
        void rejectsUnsupportedFrequency() {
            assertThrows(IllegalArgumentException.class, () -> new IcmaReference(d("2024-01-01"), 3, false));
        }
    }

    @Test
    void endBeforeStartIsRejectedByEveryConvention() {
        IcmaReference ref = new IcmaReference(d("2024-07-01"), 2, false);
        for (DayCount dc : DayCount.values()) {
            assertThrows(IllegalArgumentException.class, () -> dc.yearFraction(d("2024-07-01"), d("2024-01-01"), ref), dc.name());
        }
    }

    @ParameterizedTest
    @CsvSource({"30/360, THIRTY_360_BOND_BASIS", "act/360, ACT_360", "ACT/365F, ACT_365F",
            "'  act/act   icma ', ACT_ACT_ICMA"})
    void parsesLabels(String label, DayCount expected) {
        assertEquals(expected, DayCount.fromLabel(label));
    }

    @Test
    void unknownLabelIsAClearError() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> DayCount.fromLabel("ACT/ACT ISDA"));
        assertEquals(true, e.getMessage().contains("Supported"));
    }
}
