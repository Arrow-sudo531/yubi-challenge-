package com.yubi.bond.schedule;

import com.yubi.bond.calendar.BusinessDayConvention;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Term-sheet inputs that fully determine a coupon schedule.
 *
 * @param issueDate          accrual start of the first period (dated date); never adjusted
 * @param maturityDate       unadjusted maturity; the last period ends here
 * @param frequency          regular coupon frequency
 * @param stubType           where an irregular period goes, if the term is not whole periods
 * @param endOfMonth         if the anchor date is a month end, keep every rolled date on a month end
 * @param paymentConvention  how payment dates are moved off non-business days
 * @param adjustAccrualDates false (bond-market default): accrue on unadjusted dates, only payments move;
 *                           true: period boundaries after the issue date are also adjusted
 */
public record ScheduleRule(LocalDate issueDate, LocalDate maturityDate, Frequency frequency, StubType stubType,
                           boolean endOfMonth, BusinessDayConvention paymentConvention,
                           boolean adjustAccrualDates) {

    public ScheduleRule {
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
        Objects.requireNonNull(frequency, "frequency");
        Objects.requireNonNull(stubType, "stubType");
        Objects.requireNonNull(paymentConvention, "paymentConvention");
        if (!maturityDate.isAfter(issueDate)) {
            throw new IllegalArgumentException("maturity " + maturityDate + " must be after issue " + issueDate);
        }
    }
}
