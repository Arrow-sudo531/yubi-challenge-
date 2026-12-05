package com.yubi.bond.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * An immutable business-day calendar built from input data (never hardcoded holidays).
 *
 * <p>Holidays are stored as a sorted {@code long[]} of epoch days: lookup is a binary search
 * (O(log n)), there is no hashing, and iteration order is fixed, which keeps output deterministic.
 *
 * <p><b>Coverage.</b> A holiday list is only known for some date range. Adjusting a date outside
 * {@code [coverageStart, coverageEnd]} throws instead of silently assuming "no holidays", because a
 * missing holiday would move a payment date and misprice the bond without any warning.
 */
public final class HolidayCalendar {

    private final String name;
    private final Set<DayOfWeek> weekend;
    private final long[] holidays;          // sorted, distinct epoch days
    private final LocalDate coverageStart;  // inclusive
    private final LocalDate coverageEnd;    // inclusive

    private HolidayCalendar(String name, Set<DayOfWeek> weekend, long[] holidays,
                            LocalDate coverageStart, LocalDate coverageEnd) {
        this.name = name;
        this.weekend = weekend;
        this.holidays = holidays;
        this.coverageStart = coverageStart;
        this.coverageEnd = coverageEnd;
    }

    /**
     * @param weekend       non-business weekdays (e.g. SATURDAY, SUNDAY); must leave at least one business weekday
     * @param holidays      holiday dates; duplicates are ignored; all must lie inside the coverage range
     * @param coverageStart first date the holiday list is valid for (inclusive)
     * @param coverageEnd   last date the holiday list is valid for (inclusive)
     */
    public static HolidayCalendar of(String name, Collection<DayOfWeek> weekend, Collection<LocalDate> holidays,
                                     LocalDate coverageStart, LocalDate coverageEnd) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(weekend, "weekend");
        Objects.requireNonNull(holidays, "holidays");
        Objects.requireNonNull(coverageStart, "coverageStart");
        Objects.requireNonNull(coverageEnd, "coverageEnd");
        if (coverageEnd.isBefore(coverageStart)) {
            throw new IllegalArgumentException("Calendar " + name + ": coverage end " + coverageEnd
                    + " is before coverage start " + coverageStart);
        }
        Set<DayOfWeek> weekendSet = weekend.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(weekend);
        if (weekendSet.size() == 7) {
            throw new IllegalArgumentException("Calendar " + name + ": every weekday is a weekend day");
        }
        long[] days = holidays.stream().mapToLong(h -> {
            Objects.requireNonNull(h, "holiday date");
            if (h.isBefore(coverageStart) || h.isAfter(coverageEnd)) {
                throw new IllegalArgumentException("Calendar " + name + ": holiday " + h
                        + " is outside coverage " + coverageStart + ".." + coverageEnd);
            }
            return h.toEpochDay();
        }).sorted().distinct().toArray();
        return new HolidayCalendar(name, Set.copyOf(weekendSet), days, coverageStart, coverageEnd);
    }

    /** Saturday/Sunday weekends, no holidays, unlimited coverage. For tests and calendar-free bonds. */
    public static HolidayCalendar weekendsOnly() {
        return new HolidayCalendar("WEEKENDS_ONLY", Set.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                new long[0], LocalDate.MIN, LocalDate.MAX);
    }

    public String name() {
        return name;
    }

    public LocalDate coverageStart() {
        return coverageStart;
    }

    public LocalDate coverageEnd() {
        return coverageEnd;
    }

    public int holidayCount() {
        return holidays.length;
    }

    public boolean isBusinessDay(LocalDate date) {
        checkCovered(date);
        return !weekend.contains(date.getDayOfWeek()) && Arrays.binarySearch(holidays, date.toEpochDay()) < 0;
    }

    /** Moves {@code date} to a business day according to {@code convention}. */
    public LocalDate adjust(LocalDate date, BusinessDayConvention convention) {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(convention, "convention");
        return switch (convention) {
            case UNADJUSTED -> date;
            case FOLLOWING -> roll(date, 1);
            case PRECEDING -> roll(date, -1);
            case MODIFIED_FOLLOWING -> {
                LocalDate next = roll(date, 1);
                yield next.getMonth() == date.getMonth() ? next : roll(date, -1);
            }
        };
    }

    private LocalDate roll(LocalDate date, int step) {
        LocalDate d = date;
        // Terminates: at least one weekday is a business day and the holiday list is finite;
        // leaving the coverage range throws.
        while (!isBusinessDay(d)) {
            d = d.plusDays(step);
        }
        return d;
    }

    private void checkCovered(LocalDate date) {
        if (date.isBefore(coverageStart) || date.isAfter(coverageEnd)) {
            throw new IllegalArgumentException("Date " + date + " is outside the coverage of calendar " + name
                    + " (" + coverageStart + ".." + coverageEnd + "); holidays there are unknown");
        }
    }

    @Override
    public String toString() {
        return "HolidayCalendar[" + name + ", weekend=" + weekend + ", holidays=" + holidays.length
                + ", coverage=" + coverageStart + ".." + coverageEnd + "]";
    }
}
