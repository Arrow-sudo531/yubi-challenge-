package com.yubi.bond.schedule;

import java.time.LocalDate;
import java.util.Objects;

/**
 * One coupon period. Kept in full in the output so every cash flow can be audited.
 *
 * @param index        0-based period number
 * @param accrualStart start of accrual (inclusive)
 * @param accrualEnd   end of accrual (exclusive)
 * @param paymentDate  business-day-adjusted payment date
 * @param kind         REGULAR, or which stub this is
 */
public record CouponPeriod(int index, LocalDate accrualStart, LocalDate accrualEnd, LocalDate paymentDate,
                           Kind kind) {

    public enum Kind { REGULAR, SHORT_STUB, LONG_STUB }

    public CouponPeriod {
        Objects.requireNonNull(accrualStart, "accrualStart");
        Objects.requireNonNull(accrualEnd, "accrualEnd");
        Objects.requireNonNull(paymentDate, "paymentDate");
        Objects.requireNonNull(kind, "kind");
        if (!accrualEnd.isAfter(accrualStart)) {
            throw new IllegalArgumentException("Empty or negative period " + accrualStart + " -> " + accrualEnd);
        }
    }

    /** True if {@code date} lies in [accrualStart, accrualEnd). */
    public boolean contains(LocalDate date) {
        return !date.isBefore(accrualStart) && date.isBefore(accrualEnd);
    }
}
