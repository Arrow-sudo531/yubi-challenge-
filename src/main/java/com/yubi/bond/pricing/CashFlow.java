package com.yubi.bond.pricing;

import java.time.LocalDate;
import java.util.Objects;

/**
 * One future cash flow per 100 face, with the intermediate numbers needed to audit it.
 *
 * @param type            COUPON or REDEMPTION
 * @param accrualStart    coupon accrual start (redemption: maturity)
 * @param accrualEnd      coupon accrual end; the date discounting is measured to
 * @param paymentDate     business-day-adjusted payment date
 * @param accrualFraction coupon year fraction under the bond's day count (redemption: 0)
 * @param amount          cash amount per 100 face
 * @param periods         time from settlement to {@code accrualEnd} in coupon periods (ICMA basis);
 *                        the discount factor is {@code (1 + y/f)^-periods}
 */
public record CashFlow(Type type, LocalDate accrualStart, LocalDate accrualEnd, LocalDate paymentDate,
                       double accrualFraction, double amount, double periods) {

    public enum Type { COUPON, REDEMPTION }

    public CashFlow {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(accrualStart, "accrualStart");
        Objects.requireNonNull(accrualEnd, "accrualEnd");
        Objects.requireNonNull(paymentDate, "paymentDate");
    }
}
