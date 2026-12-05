package com.yubi.bond.schedule;

import static com.yubi.bond.schedule.CouponPeriod.Kind.LONG_STUB;
import static com.yubi.bond.schedule.CouponPeriod.Kind.REGULAR;
import static com.yubi.bond.schedule.CouponPeriod.Kind.SHORT_STUB;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Expected unadjusted dates are worked by hand and cross-checked against QuantLib's Schedule
 * (tests/reference/schedule_reference.py).
 */
class ScheduleGeneratorTest {

    static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    static Schedule gen(String issue, String maturity, Frequency f, StubType stub, boolean eom) {
        return ScheduleGenerator.generate(new ScheduleRule(d(issue), d(maturity), f, stub, eom,
                BusinessDayConvention.UNADJUSTED, false), HolidayCalendar.weekendsOnly());
    }

    /** Boundaries: first accrual start followed by every accrual end. */
    static List<LocalDate> boundaries(Schedule s) {
        List<LocalDate> out = new java.util.ArrayList<>();
        out.add(s.startDate());
        s.periods().forEach(p -> out.add(p.accrualEnd()));
        return out;
    }

    static List<LocalDate> dates(String... iso) {
        return Arrays.stream(iso).map(LocalDate::parse).toList();
    }

    static List<CouponPeriod.Kind> kinds(Schedule s) {
        return s.periods().stream().map(CouponPeriod::kind).toList();
    }

    @Test
    void regularSemiAnnual() {
        Schedule s = gen("2024-03-15", "2027-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, false);
        assertEquals(dates("2024-03-15", "2024-09-15", "2025-03-15", "2025-09-15", "2026-03-15",
                "2026-09-15", "2027-03-15"), boundaries(s));
        assertTrue(kinds(s).stream().allMatch(k -> k == REGULAR));
    }

    @Test
    void irregularTermWithoutStubIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> gen("2024-04-01", "2027-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, false));
        assertTrue(e.getMessage().contains("specify a stub type"));
    }

    @Test
    void shortFrontStub() {
        Schedule s = gen("2024-04-01", "2026-03-15", Frequency.SEMI_ANNUAL, StubType.SHORT_FRONT, false);
        assertEquals(dates("2024-04-01", "2024-09-15", "2025-03-15", "2025-09-15", "2026-03-15"), boundaries(s));
        assertEquals(List.of(SHORT_STUB, REGULAR, REGULAR, REGULAR), kinds(s));
    }

    @Test
    void longFrontStub() {
        Schedule s = gen("2024-04-01", "2026-03-15", Frequency.SEMI_ANNUAL, StubType.LONG_FRONT, false);
        assertEquals(dates("2024-04-01", "2025-03-15", "2025-09-15", "2026-03-15"), boundaries(s));
        assertEquals(List.of(LONG_STUB, REGULAR, REGULAR), kinds(s));
    }

    @Test
    void shortBackStub() {
        Schedule s = gen("2024-03-15", "2026-02-01", Frequency.SEMI_ANNUAL, StubType.SHORT_BACK, false);
        assertEquals(dates("2024-03-15", "2024-09-15", "2025-03-15", "2025-09-15", "2026-02-01"), boundaries(s));
        assertEquals(List.of(REGULAR, REGULAR, REGULAR, SHORT_STUB), kinds(s));
    }

    @Test
    void longBackStub() {
        Schedule s = gen("2024-03-15", "2026-02-01", Frequency.SEMI_ANNUAL, StubType.LONG_BACK, false);
        assertEquals(dates("2024-03-15", "2024-09-15", "2025-03-15", "2026-02-01"), boundaries(s));
        assertEquals(List.of(REGULAR, REGULAR, LONG_STUB), kinds(s));
    }

    @Test
    void termShorterThanOnePeriodIsASingleShortStubEvenIfLongRequested() {
        Schedule s = gen("2024-01-10", "2024-05-15", Frequency.SEMI_ANNUAL, StubType.LONG_FRONT, false);
        assertEquals(dates("2024-01-10", "2024-05-15"), boundaries(s));
        assertEquals(List.of(SHORT_STUB), kinds(s));
    }

    @Test
    void endOfMonthRuleOn() {
        Schedule s = gen("2024-04-30", "2026-04-30", Frequency.SEMI_ANNUAL, StubType.NONE, true);
        assertEquals(dates("2024-04-30", "2024-10-31", "2025-04-30", "2025-10-31", "2026-04-30"), boundaries(s));
    }

    @Test
    void endOfMonthRuleOff() {
        Schedule s = gen("2024-04-30", "2026-04-30", Frequency.SEMI_ANNUAL, StubType.NONE, false);
        assertEquals(dates("2024-04-30", "2024-10-30", "2025-04-30", "2025-10-30", "2026-04-30"), boundaries(s));
    }

    @Test
    void endOfFebruaryWithEom() {
        Schedule s = gen("2026-02-28", "2027-02-28", Frequency.QUARTERLY, StubType.NONE, true);
        assertEquals(dates("2026-02-28", "2026-05-31", "2026-08-31", "2026-11-30", "2027-02-28"), boundaries(s));
    }

    @Test
    void endOfFebruaryWithoutEom() {
        Schedule s = gen("2026-02-28", "2027-02-28", Frequency.QUARTERLY, StubType.NONE, false);
        assertEquals(dates("2026-02-28", "2026-05-28", "2026-08-28", "2026-11-28", "2027-02-28"), boundaries(s));
    }

    @Test
    void monthlyFrom31stDoesNotDrift() {
        // Dates come from maturity directly: 31 Dec - 10 months = 29 Feb, - 9 months = 31 Mar (not 29 Mar).
        Schedule s = gen("2024-01-31", "2024-12-31", Frequency.MONTHLY, StubType.NONE, false);
        assertEquals(11, s.periods().size());
        assertEquals(d("2024-02-29"), s.periods().get(0).accrualEnd());
        assertEquals(d("2024-03-31"), s.periods().get(1).accrualEnd());
        assertEquals(d("2024-04-30"), s.periods().get(2).accrualEnd());
    }

    @Test
    void paymentDatesAdjustedAccrualDatesNotByDefault() {
        HolidayCalendar cal = HolidayCalendar.of("TEST", List.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                List.of(d("2024-08-30")), d("2024-01-01"), d("2025-12-31"));
        // Maturity Sat 31 Aug 2024; Fri 30 Aug is a holiday; Modified Following -> Thu 29 Aug.
        ScheduleRule rule = new ScheduleRule(d("2024-02-29"), d("2024-08-31"), Frequency.SEMI_ANNUAL,
                StubType.NONE, false, BusinessDayConvention.MODIFIED_FOLLOWING, false);
        CouponPeriod p = ScheduleGenerator.generate(rule, cal).periods().get(0);
        assertEquals(d("2024-08-31"), p.accrualEnd());
        assertEquals(d("2024-08-29"), p.paymentDate());

        ScheduleRule adjusted = new ScheduleRule(d("2024-02-29"), d("2024-08-31"), Frequency.SEMI_ANNUAL,
                StubType.NONE, false, BusinessDayConvention.MODIFIED_FOLLOWING, true);
        CouponPeriod q = ScheduleGenerator.generate(adjusted, cal).periods().get(0);
        assertEquals(d("2024-02-29"), q.accrualStart()); // issue date never moves
        assertEquals(d("2024-08-29"), q.accrualEnd());
    }

    @Test
    void icmaFractionsMatchPeriodKinds() {
        Schedule s = gen("2024-04-01", "2026-03-15", Frequency.SEMI_ANNUAL, StubType.SHORT_FRONT, false);
        Schedule l = gen("2024-04-01", "2026-03-15", Frequency.SEMI_ANNUAL, StubType.LONG_FRONT, false);
        for (Schedule sch : List.of(s, l)) {
            for (CouponPeriod p : sch.periods()) {
                double yf = DayCount.ACT_ACT_ICMA.yearFraction(p.accrualStart(), p.accrualEnd(), sch.icmaReference());
                switch (p.kind()) {
                    case REGULAR -> assertEquals(0.5, yf, 1e-15);
                    case SHORT_STUB -> assertTrue(yf > 0 && yf < 0.5, "short stub yf " + yf);
                    case LONG_STUB -> assertTrue(yf > 0.5 && yf < 1.0, "long stub yf " + yf);
                }
            }
        }
    }

    @Test
    void findsPeriodContainingDate() {
        Schedule s = gen("2024-03-15", "2027-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, false);
        assertEquals(0, s.periodIndexContaining(d("2024-03-15")));
        assertEquals(0, s.periodIndexContaining(d("2024-09-14")));
        assertEquals(1, s.periodIndexContaining(d("2024-09-15")));  // coupon date starts the next period
        assertEquals(5, s.periodIndexContaining(d("2027-03-14")));
        assertEquals(-1, s.periodIndexContaining(d("2027-03-15"))); // maturity: no period left
        assertEquals(-1, s.periodIndexContaining(d("2024-03-14")));
    }

    @Test
    void adversarialTermIsBounded() {
        assertThrows(IllegalArgumentException.class,
                () -> gen("1900-01-15", "2200-01-15", Frequency.MONTHLY, StubType.NONE, false));
    }

    @Test
    void maturityMustFollowIssue() {
        assertThrows(IllegalArgumentException.class,
                () -> gen("2024-03-15", "2024-03-15", Frequency.ANNUAL, StubType.NONE, false));
    }

    @Test
    void parsesInputs() {
        assertEquals(Frequency.SEMI_ANNUAL, Frequency.parse("semi-annual"));
        assertEquals(Frequency.SEMI_ANNUAL, Frequency.parse("2"));
        assertEquals(Frequency.MONTHLY, Frequency.parse("Monthly"));
        assertEquals(StubType.LONG_BACK, StubType.parse("long back"));
        assertThrows(IllegalArgumentException.class, () -> Frequency.parse("weekly"));
        assertThrows(IllegalArgumentException.class, () -> StubType.parse("medium"));
    }
}
