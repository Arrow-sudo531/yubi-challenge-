package com.yubi.bond.daycount;

import java.time.LocalDate;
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
