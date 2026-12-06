package com.yubi.bond.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.instrument.DatedAmount;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Yield to call / put / worst as reported by the engine. */
class WorkoutTest {

    static final LocalDate SETTLE = LocalDate.of(2026, 12, 4);

    static BondResult.Priced price(double cleanPrice, List<DatedAmount> calls, List<DatedAmount> puts) {
        Bond b = Bond.create("W", 0.07, 100.0, DayCount.THIRTY_360_BOND_BASIS,
                new ScheduleRule(LocalDate.of(2024, 6, 15), LocalDate.of(2034, 6, 15), Frequency.SEMI_ANNUAL,
                        StubType.NONE, false, BusinessDayConvention.FOLLOWING, false),
                HolidayCalendar.weekendsOnly(), List.of(), calls, puts);
        return assertInstanceOf(BondResult.Priced.class, BatchEngine.priceOne(
                new BondRecord.Valid(0, "W", 1, b, SETTLE, new Quote(Quote.Type.CLEAN, cleanPrice)), null, null));
    }

    static final List<DatedAmount> CALLS = List.of(new DatedAmount(LocalDate.of(2026, 6, 15), 102.0),
            new DatedAmount(LocalDate.of(2028, 6, 15), 101.0), new DatedAmount(LocalDate.of(2030, 6, 15), 100.0));

    @Test
    void premiumBondIsWorstToTheCallDiscountBondToMaturity() {
        BondResult.Priced premium = price(106.0, CALLS, List.of());
        BondResult.Workouts w = premium.workouts();
        assertEquals(1, w.expired(), "the 2026-06-15 call is before settlement");
        assertEquals(2, w.items().size());
        assertTrue(w.worst().startsWith("CALL"), w.worst());
        assertTrue(w.yieldToWorst() < premium.yield());
        for (BondResult.Workout s : w.items()) {
            assertTrue(w.yieldToWorst() <= s.yield());
        }

        BondResult.Priced discount = price(92.0, CALLS, List.of());
        assertEquals("MATURITY", discount.workouts().worst());
        assertEquals(discount.yield(), discount.workouts().yieldToWorst());
        // price to worst never exceeds the clean price
        assertTrue(discount.workouts().priceToWorst() <= discount.clean());
    }

    @Test
    void putsAreReportedButDoNotEnterTheWorstCase() {
        BondResult.Priced p = price(90.0, List.of(), List.of(new DatedAmount(LocalDate.of(2029, 6, 15), 100.0)));
        BondResult.Workout put = p.workouts().items().get(0);
        assertEquals("PUT", put.type());
        assertTrue(put.yield() > p.yield(), "a put at par on a discount bond raises the yield");
        assertEquals("MATURITY", p.workouts().worst());
        assertEquals(p.yield(), p.workouts().yieldToWorst());
    }

    @Test
    void bulletBondHasNoWorkoutSection() {
        assertNull(price(99.0, List.of(), List.of()).workouts());
    }
}
