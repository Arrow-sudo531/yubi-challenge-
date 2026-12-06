package com.yubi.bond.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.instrument.DatedAmount;
import com.yubi.bond.risk.YieldSolver;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Amortization and yield to call against QuantLib 1.44 (tests/reference/features_reference.py, output
 * in features_reference.txt, printed to 12 decimals; hence 1e-9). QuantLib quotes an amortized bond per
 * 100 of outstanding notional; the script scales to the engine's per-100-original-face convention.
 */
class FeaturesReferenceTest {

    static ScheduleRule semi(String issue, String maturity) {
        return new ScheduleRule(LocalDate.parse(issue), LocalDate.parse(maturity), Frequency.SEMI_ANNUAL,
                StubType.NONE, false, BusinessDayConvention.UNADJUSTED, false);
    }

    @Test
    void amortizingBondMatchesQuantLibAmortizingFixedRateBond() {
        Bond b = Bond.create("E", 0.06, 100.0, DayCount.THIRTY_360_BOND_BASIS, semi("2025-01-15", "2030-01-15"),
                HolidayCalendar.weekendsOnly(),
                List.of(new DatedAmount(LocalDate.of(2027, 1, 15), 25.0), new DatedAmount(LocalDate.of(2028, 1, 15), 25.0)),
                List.of(), List.of());
        SettledBond e = BondPricer.settle(b, LocalDate.of(2026, 6, 10));
        assertEquals(104.020821938696, BondPricer.dirtyPrice(e, 0.0525), 1e-9);
        assertEquals(101.604155272030, BondPricer.cleanPrice(e, 0.0525), 1e-9);
        assertEquals(2.416666666667, e.accruedInterest(), 1e-9);

        SettledBond e2 = BondPricer.settle(b, LocalDate.of(2027, 10, 1));
        assertEquals(76.798268628774, BondPricer.dirtyPrice(e2, 0.0525), 1e-9);
        assertEquals(75.848268628774, BondPricer.cleanPrice(e2, 0.0525), 1e-9);
        assertEquals(0.95, e2.accruedInterest(), 1e-9);
    }

    @Test
    void yieldToCallMatchesQuantLibBondCutAtTheCallDate() {
        DatedAmount call = new DatedAmount(LocalDate.of(2029, 3, 15), 101.0);
        Bond b = Bond.create("F", 0.08, 100.0, DayCount.THIRTY_360_BOND_BASIS, semi("2024-03-15", "2034-03-15"),
                HolidayCalendar.weekendsOnly(), List.of(), List.of(call), List.of());
        SettledBond sb = BondPricer.settle(b, LocalDate.of(2026, 12, 4));
        double ytc = YieldSolver.solveFromClean(BondPricer.toExercise(sb, call), 104.0).yield();
        assertEquals(0.064959991539, ytc, 1e-11);
    }
}
