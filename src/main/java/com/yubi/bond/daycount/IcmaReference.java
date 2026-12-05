package com.yubi.bond.daycount;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.YearMonth;
import java.util.Objects;

/**
 * The regular coupon grid that Act/Act ICMA measures against.
 *
 * <p>Notional coupon date {@code k} is {@code anchor + k * (12 / frequency)} months. Each date is
 * computed directly from the anchor, never by stepping from the previous date, so day-of-month
 * never drifts (31 Jan -> 28 Feb -> 28 Mar would be wrong). If {@code endOfMonth} is true, every
 * notional date is moved to the last day of its month.
 *
 * @param anchor     any regular (unadjusted) coupon date of the bond, typically maturity
 * @param frequency  coupons per year: 1, 2, 4 or 12
 * @param endOfMonth apply the end-of-month rule to notional dates
 */
public record IcmaReference(LocalDate anchor, int frequency, boolean endOfMonth) {

    public IcmaReference {
        Objects.requireNonNull(anchor, "anchor");
        if (frequency != 1 && frequency != 2 && frequency != 4 && frequency != 12) {
            throw new IllegalArgumentException("ICMA frequency must be 1, 2, 4 or 12; got " + frequency);
        }
    }

    /** Months between consecutive notional coupon dates. */
    public int periodMonths() {
        return 12 / frequency;
    }

    /** Notional coupon date number {@code k} (k = 0 is the anchor; negative k is earlier). */
    public LocalDate notionalDate(int k) {
        LocalDate date = anchor.plusMonths((long) k * periodMonths());
        if (endOfMonth) {
            date = YearMonth.from(date).atEndOfMonth();
        }
        return date;
    }

    /**
     * Length of {@code [start, end)} in coupon periods on this grid: each notional period P contributes
     * {@code overlapDays(P) / days(P)}. Whole periods contribute exactly 1, so only the first and last
     * partial periods need a division, giving O(1) work and two roundings:
     * {@code (firstPartial + lastPartial) + wholePeriods}. On a regular coupon date the result is an
     * exact integer.
     */
    public double periodsBetween(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("end " + end + " is before start " + start);
        }
        if (start.equals(end)) {
            return 0.0;
        }
        int k = indexAtOrBefore(start);
        int m = indexAtOrBefore(end);
        LocalDate kStart = notionalDate(k);
        LocalDate kEnd = notionalDate(k + 1);
        if (k == m) {
            return (double) ChronoUnit.DAYS.between(start, end) / ChronoUnit.DAYS.between(kStart, kEnd);
        }
        double first = (double) ChronoUnit.DAYS.between(start, kEnd) / ChronoUnit.DAYS.between(kStart, kEnd);
        LocalDate mStart = notionalDate(m);
        double last = mStart.equals(end) ? 0.0
                : (double) ChronoUnit.DAYS.between(mStart, end) / ChronoUnit.DAYS.between(mStart, notionalDate(m + 1));
        return (first + last) + (m - k - 1);
    }

    /** Largest k with {@code notionalDate(k) <= date}. */
    int indexAtOrBefore(LocalDate date) {
        long monthsApart = (date.getYear() - anchor.getYear()) * 12L
                + (date.getMonthValue() - anchor.getMonthValue());
        int k = (int) Math.floorDiv(monthsApart, (long) periodMonths()) + 1;
        // Estimate is within one or two steps; correct it exactly.
        while (notionalDate(k).isAfter(date)) {
            k--;
        }
        while (!notionalDate(k + 1).isAfter(date)) {
            k++;
        }
        return k;
    }
}
