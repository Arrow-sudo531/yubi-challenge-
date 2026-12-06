package com.yubi.bond.instrument;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.schedule.CouponPeriod;
import com.yubi.bond.schedule.Schedule;
import com.yubi.bond.schedule.ScheduleGenerator;
import com.yubi.bond.schedule.ScheduleRule;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * An immutable fixed-coupon or zero-coupon bond, with its schedule generated once at creation.
 *
 * <p>All amounts are per 100 of <b>original</b> face value. A zero-coupon bond is a bond with
 * {@code couponRate = 0}: it pays only principal, and its schedule is still needed because it defines
 * the yield compounding periods.
 *
 * <h2>Amortization</h2>
 * Each entry repays {@code amount} per 100 original face on a coupon date (an accrual end before
 * maturity). Coupons accrue on the outstanding face at the start of each period; the final redemption
 * is {@code redemption * outstanding / 100}. Repayments must be positive and sum to less than 100.
 *
 * <h2>Calls and puts</h2>
 * Each entry is an exercise date (a coupon date before maturity) and price per 100 of outstanding
 * face. They do not change the bond's own cash flows; they define the workout scenarios (yield to call,
 * yield to put, yield to worst). No option model is applied.
 *
 * @param id              identifier echoed in the output
 * @param couponRate      annual coupon rate as a decimal (0.05 = 5%); 0 for zero-coupon
 * @param redemption      amount repaid at maturity per 100 face (usually 100)
 * @param dayCount        coupon accrual day count
 * @param scheduleRule    dates, frequency, stubs, end-of-month and payment adjustment
 * @param schedule        generated from {@code scheduleRule} and the calendar
 * @param amortization    principal repayments before maturity, ascending dates (empty for a bullet)
 * @param calls           issuer call dates and prices, ascending dates
 * @param puts            holder put dates and prices, ascending dates
 */
public record Bond(String id, double couponRate, double redemption, DayCount dayCount,
                   ScheduleRule scheduleRule, Schedule schedule, List<DatedAmount> amortization,
                   List<DatedAmount> calls, List<DatedAmount> puts) {

    /** Upper bound on coupon rate, as a sanity check on input units (1.0 = 100% a year). */
    public static final double MAX_COUPON_RATE = 1.0;

    public Bond {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(dayCount, "dayCount");
        Objects.requireNonNull(scheduleRule, "scheduleRule");
        Objects.requireNonNull(schedule, "schedule");
        amortization = List.copyOf(amortization);
        calls = List.copyOf(calls);
        puts = List.copyOf(puts);
        if (!Double.isFinite(couponRate) || couponRate < 0 || couponRate > MAX_COUPON_RATE) {
            throw new IllegalArgumentException("couponRate must be a decimal in [0, " + MAX_COUPON_RATE
                    + "] (0.05 = 5%, or write 5%); got " + couponRate);
        }
        if (!Double.isFinite(redemption) || redemption <= 0) {
            throw new IllegalArgumentException("redemption must be positive; got " + redemption);
        }
        Set<LocalDate> couponDates = new HashSet<>();
        List<CouponPeriod> ps = schedule.periods();
        for (int i = 0; i < ps.size() - 1; i++) {
            couponDates.add(ps.get(i).accrualEnd());
        }
        checkDated("amortization", amortization, couponDates);
        checkDated("call_schedule", calls, couponDates);
        checkDated("put_schedule", puts, couponDates);
        double repaid = 0.0;
        for (DatedAmount a : amortization) {
            if (!(a.amount() > 0.0)) {
                throw new IllegalArgumentException("amortization amount on " + a.date() + " must be positive; got "
                        + a.amount());
            }
            repaid += a.amount();
        }
        if (!(repaid < 100.0)) {
            throw new IllegalArgumentException("amortization repays " + repaid
                    + " per 100 before maturity; it must leave a positive amount for the final redemption");
        }
        for (DatedAmount c : calls) {
            positivePrice("call_schedule", c);
        }
        for (DatedAmount p : puts) {
            positivePrice("put_schedule", p);
        }
    }

    private static void checkDated(String field, List<DatedAmount> items, Set<LocalDate> couponDates) {
        LocalDate prev = null;
        for (DatedAmount d : items) {
            if (!Double.isFinite(d.amount())) {
                throw new IllegalArgumentException(field + ": amount on " + d.date() + " must be finite");
            }
            if (prev != null && !d.date().isAfter(prev)) {
                throw new IllegalArgumentException(field + ": dates must be strictly increasing (" + prev + ", "
                        + d.date() + ")");
            }
            if (!couponDates.contains(d.date())) {
                throw new IllegalArgumentException(field + ": " + d.date()
                        + " is not a coupon date before maturity (accrual end dates of the schedule)");
            }
            prev = d.date();
        }
    }

    private static void positivePrice(String field, DatedAmount d) {
        if (!(d.amount() > 0.0)) {
            throw new IllegalArgumentException(field + ": price on " + d.date() + " must be positive; got "
                    + d.amount());
        }
    }

    /** Builds a bullet bond and its schedule. */
    public static Bond create(String id, double couponRate, double redemption, DayCount dayCount,
                              ScheduleRule rule, HolidayCalendar calendar) {
        return create(id, couponRate, redemption, dayCount, rule, calendar, List.of(), List.of(), List.of());
    }

    /** Builds the bond and its schedule, with amortization and call/put schedules. */
    public static Bond create(String id, double couponRate, double redemption, DayCount dayCount,
                              ScheduleRule rule, HolidayCalendar calendar, List<DatedAmount> amortization,
                              List<DatedAmount> calls, List<DatedAmount> puts) {
        return new Bond(id, couponRate, redemption, dayCount, rule, ScheduleGenerator.generate(rule, calendar),
                amortization, calls, puts);
    }

    public boolean isZeroCoupon() {
        return couponRate == 0.0;
    }

    /** Face outstanding (per 100 original) after every repayment dated on or before {@code date}. */
    public double outstandingAfter(LocalDate date) {
        double out = 100.0;
        for (DatedAmount a : amortization) {
            if (!a.date().isAfter(date)) {
                out -= a.amount();
            }
        }
        return out;
    }
}
