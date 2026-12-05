package com.yubi.bond.instrument;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.schedule.Schedule;
import com.yubi.bond.schedule.ScheduleGenerator;
import com.yubi.bond.schedule.ScheduleRule;
import java.util.Objects;

/**
 * An immutable fixed-coupon or zero-coupon bullet bond, with its schedule generated once at creation.
 *
 * <p>All amounts are per 100 of face value. A zero-coupon bond is a bond with {@code couponRate = 0}:
 * it pays only the redemption, and its schedule is still needed because it defines the yield
 * compounding periods.
 *
 * @param id              identifier echoed in the output
 * @param couponRate      annual coupon rate as a decimal (0.05 = 5%); 0 for zero-coupon
 * @param redemption      amount repaid at maturity per 100 face (usually 100)
 * @param dayCount        coupon accrual day count
 * @param scheduleRule    dates, frequency, stubs, end-of-month and payment adjustment
 * @param schedule        generated from {@code scheduleRule} and the calendar
 */
public record Bond(String id, double couponRate, double redemption, DayCount dayCount,
                   ScheduleRule scheduleRule, Schedule schedule) {

    /** Upper bound on coupon rate, as a sanity check on input units (1.0 = 100% a year). */
    public static final double MAX_COUPON_RATE = 1.0;

    public Bond {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(dayCount, "dayCount");
        Objects.requireNonNull(scheduleRule, "scheduleRule");
        Objects.requireNonNull(schedule, "schedule");
        if (!Double.isFinite(couponRate) || couponRate < 0 || couponRate > MAX_COUPON_RATE) {
            throw new IllegalArgumentException("couponRate must be a decimal in [0, " + MAX_COUPON_RATE
                    + "] (0.05 = 5%); got " + couponRate);
        }
        if (!Double.isFinite(redemption) || redemption <= 0) {
            throw new IllegalArgumentException("redemption must be positive; got " + redemption);
        }
    }

    /** Builds the bond and its schedule. */
    public static Bond create(String id, double couponRate, double redemption, DayCount dayCount,
                              ScheduleRule rule, HolidayCalendar calendar) {
        return new Bond(id, couponRate, redemption, dayCount, rule, ScheduleGenerator.generate(rule, calendar));
    }

    public boolean isZeroCoupon() {
        return couponRate == 0.0;
    }
}
