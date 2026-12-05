package com.yubi.bond.calendar;

import static com.yubi.bond.calendar.BusinessDayConvention.FOLLOWING;
import static com.yubi.bond.calendar.BusinessDayConvention.MODIFIED_FOLLOWING;
import static com.yubi.bond.calendar.BusinessDayConvention.PRECEDING;
import static com.yubi.bond.calendar.BusinessDayConvention.UNADJUSTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HolidayCalendarTest {

    static final List<DayOfWeek> SAT_SUN = List.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

    /** Test calendar. Holidays include a Friday before a month-end weekend and back-to-back holidays. */
    static HolidayCalendar testCalendar() {
        return HolidayCalendar.of("TEST", SAT_SUN, List.of(
                d("2024-03-29"),   // Friday (Good Friday)
                d("2024-08-30"),   // Friday before Sat 31 Aug
                d("2024-12-25"), d("2024-12-26"),
                d("2025-01-01"),
                d("2024-12-25")),  // duplicate on purpose: ignored
                d("2024-01-01"), d("2025-12-31"));
    }

    static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource({
        "2024-08-31, FOLLOWING,          2024-09-02", // Sat -> Mon
        "2024-08-31, MODIFIED_FOLLOWING, 2024-08-29", // Mon is next month -> back; Fri 30 is a holiday -> Thu
        "2024-08-31, PRECEDING,          2024-08-29", // Sat -> Fri (holiday) -> Thu
        "2024-12-25, FOLLOWING,          2024-12-27", // two holidays in a row
        "2024-12-25, PRECEDING,          2024-12-24",
        "2024-03-30, FOLLOWING,          2024-04-01", // Sat; Fri 29 is a holiday
        "2024-03-30, MODIFIED_FOLLOWING, 2024-03-28", // Mon 1 Apr is next month -> back past holiday
        "2025-01-01, PRECEDING,          2024-12-31", // crosses a year end
        "2025-01-01, FOLLOWING,          2025-01-02",
        "2024-08-31, UNADJUSTED,         2024-08-31",
        "2024-06-12, MODIFIED_FOLLOWING, 2024-06-12", // already a business day
    })
    void adjusts(String date, BusinessDayConvention bdc, String expected) {
        assertEquals(d(expected), testCalendar().adjust(d(date), bdc));
    }

    @Test
    void businessDays() {
        HolidayCalendar cal = testCalendar();
        assertTrue(cal.isBusinessDay(d("2024-08-29")));
        assertFalse(cal.isBusinessDay(d("2024-08-30")));  // holiday
        assertFalse(cal.isBusinessDay(d("2024-08-31")));  // Saturday
        assertEquals(5, cal.holidayCount());               // duplicate removed
    }

    @Test
    void datesOutsideCoverageAreRejectedNotGuessed() {
        HolidayCalendar cal = testCalendar();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> cal.adjust(d("2026-01-03"), FOLLOWING));
        assertTrue(e.getMessage().contains("outside the coverage"));
        assertThrows(IllegalArgumentException.class, () -> cal.isBusinessDay(d("2023-12-31")));
    }

    @Test
    void rollingPastCoverageEndIsRejected() {
        HolidayCalendar cal = HolidayCalendar.of("EDGE", SAT_SUN, List.of(), d("2024-01-01"), d("2024-08-31"));
        assertThrows(IllegalArgumentException.class, () -> cal.adjust(d("2024-08-31"), FOLLOWING));
    }

    @Test
    void invalidCalendarsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> HolidayCalendar.of("X", EnumSet.allOf(DayOfWeek.class),
                List.of(), d("2024-01-01"), d("2024-12-31")));
        assertThrows(IllegalArgumentException.class, () -> HolidayCalendar.of("X", SAT_SUN,
                List.of(d("2025-06-01")), d("2024-01-01"), d("2024-12-31")));
        assertThrows(IllegalArgumentException.class, () -> HolidayCalendar.of("X", SAT_SUN,
                List.of(), d("2024-12-31"), d("2024-01-01")));
    }

    @Test
    void customWeekendIsRespected() {
        // e.g. a Friday/Saturday weekend
        HolidayCalendar cal = HolidayCalendar.of("FRISAT", List.of(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY),
                List.of(), d("2024-01-01"), d("2024-12-31"));
        assertEquals(d("2024-06-09"), cal.adjust(d("2024-06-07"), FOLLOWING)); // Fri -> Sun
    }

    @ParameterizedTest
    @CsvSource({"Modified Following, MODIFIED_FOLLOWING", "mf, MODIFIED_FOLLOWING", "following, FOLLOWING",
            "Preceding, PRECEDING", "none, UNADJUSTED"})
    void parsesConventions(String text, BusinessDayConvention expected) {
        assertEquals(expected, BusinessDayConvention.parse(text));
    }

    @Test
    void rejectsUnknownConvention() {
        assertThrows(IllegalArgumentException.class, () -> BusinessDayConvention.parse("nearest"));
        assertEquals(PRECEDING, BusinessDayConvention.parse("P"));
        assertEquals(MODIFIED_FOLLOWING, BusinessDayConvention.parse("MODIFIED-FOLLOWING"));
        assertEquals(UNADJUSTED, BusinessDayConvention.parse("Unadjusted"));
    }
}
