package com.yubi.bond.schedule;

import com.yubi.bond.daycount.IcmaReference;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * An immutable coupon schedule plus the regular coupon grid that Act/Act ICMA needs.
 *
 * @param periods      contiguous periods: each accrualEnd equals the next accrualStart
 * @param frequency    regular coupon frequency
 * @param icmaReference regular grid (anchor, frequency, end-of-month) used for ICMA year fractions
 */
public record Schedule(List<CouponPeriod> periods, Frequency frequency, IcmaReference icmaReference) {

    public Schedule {
        Objects.requireNonNull(frequency, "frequency");
        Objects.requireNonNull(icmaReference, "icmaReference");
        periods = List.copyOf(periods);
        if (periods.isEmpty()) {
            throw new IllegalArgumentException("Schedule has no periods");
        }
        for (int i = 1; i < periods.size(); i++) {
            if (!periods.get(i).accrualStart().equals(periods.get(i - 1).accrualEnd())) {
                throw new IllegalArgumentException("Schedule is not contiguous at period " + i);
            }
        }
    }

    public LocalDate startDate() {
        return periods.get(0).accrualStart();
    }

    public LocalDate endDate() {
        return periods.get(periods.size() - 1).accrualEnd();
    }

    /**
     * Index of the period whose accrual range [start, end) contains {@code date}, or -1 if the date is
     * before the first period or on/after the last period end. Binary search: O(log n).
     */
    public int periodIndexContaining(LocalDate date) {
        int lo = 0;
        int hi = periods.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            CouponPeriod p = periods.get(mid);
            if (date.isBefore(p.accrualStart())) {
                hi = mid - 1;
            } else if (!date.isBefore(p.accrualEnd())) {
                lo = mid + 1;
            } else {
                return mid;
            }
        }
        return -1;
    }
}
