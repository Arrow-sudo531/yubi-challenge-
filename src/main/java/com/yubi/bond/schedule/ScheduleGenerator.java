package com.yubi.bond.schedule;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.IcmaReference;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generates coupon schedules. Pure function of ({@link ScheduleRule}, {@link HolidayCalendar}).
 *
 * <p>Algorithm:
 * <ol>
 *   <li>Choose the anchor: maturity for front stubs (roll backward), issue date for back stubs
 *       (roll forward).</li>
 *   <li>Regular date k is {@code anchor + k * months}, computed from the anchor directly (no drift),
 *       moved to month end if the end-of-month rule is active. The same grid object is handed to
 *       Act/Act ICMA, so the schedule and the day count can never disagree.</li>
 *   <li>If the grid does not land exactly on the other end, the leftover is a short stub, or is merged
 *       into the neighbouring regular period to make a long stub. {@code NONE} rejects it.</li>
 *   <li>Payment dates are adjusted with the calendar; accrual dates only if requested.</li>
 * </ol>
 */
public final class ScheduleGenerator {

    /** Upper bound on periods (100 years of monthly coupons); guards against adversarial input. */
    public static final int MAX_PERIODS = 1200;

    private ScheduleGenerator() {
    }

    /** Ascending unadjusted boundaries (first = issue, last = maturity) and the stub, if any. */
    private record Boundaries(List<LocalDate> dates, CouponPeriod.Kind stubKind) {
    }

    public static Schedule generate(ScheduleRule rule, HolidayCalendar calendar) {
        boolean backward = rule.stubType().rollsBackward();
        LocalDate anchor = backward ? rule.maturityDate() : rule.issueDate();
        boolean eomActive = rule.endOfMonth() && isMonthEnd(anchor);
        IcmaReference grid = new IcmaReference(anchor, rule.frequency().perYear(), eomActive);

        Boundaries b = backward ? rollBackward(rule, grid) : rollForward(rule, grid);
        List<LocalDate> dates = b.dates();
        int periodCount = dates.size() - 1;
        int stubIndex = b.stubKind() == null ? -1 : (backward ? 0 : periodCount - 1);

        List<CouponPeriod> periods = new ArrayList<>(periodCount);
        for (int i = 0; i < periodCount; i++) {
            LocalDate start = dates.get(i);
            LocalDate end = dates.get(i + 1);
            LocalDate payment = calendar.adjust(end, rule.paymentConvention());
            if (rule.adjustAccrualDates()) {
                start = i == 0 ? start : calendar.adjust(start, rule.paymentConvention());
                end = calendar.adjust(end, rule.paymentConvention());
            }
            CouponPeriod.Kind kind = i == stubIndex ? b.stubKind() : CouponPeriod.Kind.REGULAR;
            periods.add(new CouponPeriod(i, start, end, payment, kind));
        }
        return new Schedule(periods, rule.frequency(), grid);
    }

    /** Front stubs: regular dates rolled back from maturity while strictly after issue. */
    private static Boundaries rollBackward(ScheduleRule rule, IcmaReference grid) {
        List<LocalDate> dates = new ArrayList<>(); // descending: maturity first
        int k = 0;
        LocalDate d = grid.notionalDate(k);
        while (d.isAfter(rule.issueDate())) {
            dates.add(d);
            checkSize(dates.size());
            d = grid.notionalDate(--k);
        }
        CouponPeriod.Kind stub = null;
        if (!d.equals(rule.issueDate())) {
            stub = stubKind(rule, dates.size(), StubType.LONG_FRONT);
            if (stub == CouponPeriod.Kind.LONG_STUB) {
                dates.remove(dates.size() - 1); // merge into the first regular period
            }
        }
        dates.add(rule.issueDate());
        Collections.reverse(dates);
        return new Boundaries(dates, stub);
    }

    /** Back stubs: regular dates rolled forward from issue while strictly before maturity. */
    private static Boundaries rollForward(ScheduleRule rule, IcmaReference grid) {
        List<LocalDate> dates = new ArrayList<>();
        dates.add(rule.issueDate());
        int k = 1;
        LocalDate d = grid.notionalDate(k);
        while (d.isBefore(rule.maturityDate())) {
            dates.add(d);
            checkSize(dates.size());
            d = grid.notionalDate(++k);
        }
        CouponPeriod.Kind stub = null;
        if (!d.equals(rule.maturityDate())) {
            stub = stubKind(rule, dates.size(), StubType.LONG_BACK);
            if (stub == CouponPeriod.Kind.LONG_STUB) {
                dates.remove(dates.size() - 1); // merge into the last regular period
            }
        }
        dates.add(rule.maturityDate());
        return new Boundaries(dates, stub);
    }

    /**
     * Kind of the irregular period. {@code dateCount} is the number of dates already collected
     * (including the anchor). A long stub needs a regular period to merge with: at least two dates.
     * If there is none (the whole term is shorter than one period) the single period is short.
     */
    private static CouponPeriod.Kind stubKind(ScheduleRule rule, int dateCount, StubType longType) {
        if (rule.stubType() == StubType.NONE) {
            throw new IllegalArgumentException("Issue " + rule.issueDate() + " to maturity " + rule.maturityDate()
                    + " is not a whole number of " + rule.frequency() + " periods; specify a stub type");
        }
        return rule.stubType() == longType && dateCount >= 2
                ? CouponPeriod.Kind.LONG_STUB : CouponPeriod.Kind.SHORT_STUB;
    }

    private static void checkSize(int n) {
        if (n > MAX_PERIODS) {
            throw new IllegalArgumentException("Schedule exceeds " + MAX_PERIODS + " periods");
        }
    }

    static boolean isMonthEnd(LocalDate d) {
        return d.equals(YearMonth.from(d).atEndOfMonth());
    }
}
