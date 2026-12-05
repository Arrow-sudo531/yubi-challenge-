package com.yubi.bond.bench;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.engine.BondRecord;
import com.yubi.bond.engine.Quote;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.SettledBond;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * SYNTHETIC benchmark portfolio, reproducible from its seed. Mix: all frequencies, day counts and
 * stub types; 1 to 40 year maturities; 10% zero-coupon. Quotes are 50% clean, 25% dirty (both
 * force a yield solve) and 25% yield, generated from a random yield in [1%, 12%] so every record prices.
 */
public final class SyntheticPortfolio {

    private SyntheticPortfolio() {
    }

    public static List<BondRecord> generate(int n, long seed, LocalDate settlement, HolidayCalendar calendar) {
        SplittableRandom rnd = new SplittableRandom(seed);
        Frequency[] freqs = Frequency.values();
        DayCount[] dcs = DayCount.values();
        StubType[] irregular = {StubType.SHORT_FRONT, StubType.LONG_FRONT, StubType.SHORT_BACK, StubType.LONG_BACK};
        BusinessDayConvention[] bdcs = {BusinessDayConvention.FOLLOWING, BusinessDayConvention.MODIFIED_FOLLOWING,
            BusinessDayConvention.PRECEDING};
        List<BondRecord> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Frequency f = freqs[rnd.nextInt(freqs.length)];
            LocalDate issue = settlement.minusDays(rnd.nextInt(0, 3 * 365));
            LocalDate maturity = settlement.plusDays(rnd.nextInt(365, 40 * 365));
            double coupon = rnd.nextInt(10) == 0 ? 0.0 : rnd.nextInt(50, 1200) / 10000.0;
            Bond bond = Bond.create("SYN-" + i, coupon, 100.0, dcs[rnd.nextInt(dcs.length)],
                    new ScheduleRule(issue, maturity, f, irregular[rnd.nextInt(irregular.length)], rnd.nextBoolean(),
                            bdcs[rnd.nextInt(bdcs.length)], false), calendar);
            double y = 0.01 + 0.11 * rnd.nextDouble();
            SettledBond sb = BondPricer.settle(bond, settlement);
            int kind = rnd.nextInt(4);
            Quote q = switch (kind) {
                case 0, 1 -> new Quote(Quote.Type.CLEAN, BondPricer.cleanPrice(sb, y));
                case 2 -> new Quote(Quote.Type.DIRTY, BondPricer.dirtyPrice(sb, y));
                default -> new Quote(Quote.Type.YIELD, y);
            };
            out.add(new BondRecord.Valid(i, bond.id(), i + 1, bond, settlement, q));
        }
        return List.copyOf(out);
    }
}
