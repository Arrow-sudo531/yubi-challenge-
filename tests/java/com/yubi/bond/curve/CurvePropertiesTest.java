package com.yubi.bond.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.CashFlow;
import com.yubi.bond.pricing.SettledBond;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

/**
 * Curve invariants on random markets (fixed seed). Each market is generated from a known log-linear
 * "true" curve: deposit rates and par coupons are computed from it, then bootstrapped back.
 * Bootstrapping must (1) reprice every input and (2) recover the true discount factors at the nodes.
 */
class CurvePropertiesTest {

    static final String SEED = "20261206";

    record Market(LocalDate ref, List<CurveInstrument> instruments, DiscountCurve truth) {
    }

    /** Builds a random market from a random true curve. {@code marketSeed} drives a java.util.Random. */
    static Market randomMarket(long marketSeed) {
        Random rnd = new Random(marketSeed);
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();
        LocalDate ref = LocalDate.of(2000, 1, 3).plusDays(rnd.nextInt(9000));

        // Choose instruments and their node dates.
        List<int[]> deposits = new ArrayList<>(); // {months}
        for (int m = 1; m <= 11; m++) {
            if (rnd.nextInt(4) == 0) {
                deposits.add(new int[] {m});
            }
        }
        List<Integer> bondYears = new ArrayList<>();
        for (int y = 1; y <= 30; y++) {
            if (rnd.nextInt(3) == 0) {
                bondYears.add(y);
            }
        }
        if (bondYears.isEmpty()) {
            bondYears.add(1 + rnd.nextInt(30));
        }
        Frequency[] freqs = Frequency.values();
        DayCount[] bondDcs = {DayCount.ACT_ACT_ICMA, DayCount.THIRTY_360_BOND_BASIS, DayCount.ACT_365F};
        BusinessDayConvention[] bdcs = BusinessDayConvention.values();

        // Node date -> spec. TreeMap keeps node order deterministic.
        TreeMap<LocalDate, Object[]> nodes = new TreeMap<>();
        for (int[] dep : deposits) {
            LocalDate mat = ref.plusMonths(dep[0]);
            nodes.put(mat, new Object[] {"DEP", mat, rnd.nextBoolean() ? DayCount.ACT_360 : DayCount.ACT_365F});
        }
        for (int y : bondYears) {
            Frequency f = freqs[rnd.nextInt(freqs.length)];
            DayCount dc = bondDcs[rnd.nextInt(bondDcs.length)];
            BusinessDayConvention bdc = bdcs[rnd.nextInt(bdcs.length)];
            LocalDate mat = ref.plusYears(y);
            LocalDate node = cal.adjust(mat, bdc);
            nodes.put(node, new Object[] {"BOND", mat, f, dc, bdc});
        }

        // True curve: random flat forwards in [0%, 10%] per segment.
        List<LocalDate> dates = new ArrayList<>(nodes.keySet());
        List<Double> dfs = new ArrayList<>();
        double logDf = 0.0;
        double tPrev = 0.0;
        for (LocalDate date : dates) {
            double t = DiscountCurve.timeBetween(ref, date);
            logDf -= 0.10 * rnd.nextDouble() * (t - tPrev);
            dfs.add(Math.exp(logDf));
            tPrev = t;
        }
        DiscountCurve truth = DiscountCurve.of(ref, dates, dfs);

        // Quotes implied by the true curve.
        List<CurveInstrument> instruments = new ArrayList<>();
        for (var e : nodes.entrySet()) {
            Object[] spec = e.getValue();
            if (spec[0].equals("DEP")) {
                LocalDate mat = (LocalDate) spec[1];
                DayCount dc = (DayCount) spec[2];
                double tau = dc.yearFraction(ref, mat);
                double rate = (1.0 / truth.discountFactor(mat) - 1.0) / tau;
                instruments.add(new CurveInstrument.Deposit("D" + mat, mat, rate, dc));
            } else {
                LocalDate mat = (LocalDate) spec[1];
                Frequency f = (Frequency) spec[2];
                DayCount dc = (DayCount) spec[3];
                BusinessDayConvention bdc = (BusinessDayConvention) spec[4];
                // Par coupon c: c * sum(100 yf_i DF_i) + 100 DF_n = 100.
                Bond unit = Bond.create("U", 0.01, 100.0, dc, new ScheduleRule(ref, mat, f, StubType.SHORT_FRONT,
                        false, bdc, false), cal);
                double annuity = 0.0;
                double dfLast = 0.0;
                for (CashFlow cf : BondPricer.allCashFlows(unit)) {
                    double df = truth.discountFactor(cf.paymentDate());
                    if (cf.type() == CashFlow.Type.COUPON) {
                        annuity += 100.0 * cf.accrualFraction() * df;
                    } else {
                        dfLast = df;
                    }
                }
                double coupon = (100.0 - 100.0 * dfLast) / annuity;
                instruments.add(new CurveInstrument.ParBond("B" + mat, mat, coupon, f, dc, bdc));
            }
        }
        return new Market(ref, instruments, truth);
    }

    @Property(tries = 300, seed = SEED)
    void bootstrapRepricesInputsAndRecoversTrueCurve(@ForAll @LongRange(min = 1, max = Long.MAX_VALUE) long marketSeed) {
        Market m = randomMarket(marketSeed);
        CurveBootstrapper.Result r = CurveBootstrapper.bootstrap(m.ref(), m.instruments(), HolidayCalendar.weekendsOnly());
        for (CurveBootstrapper.Node n : r.nodes()) {
            double tol = n.type().equals("DEPOSIT") ? 1e-13 : 1e-9;
            assertEquals(0.0, n.repricingError(), tol, "market seed " + marketSeed + ": " + n);
        }
        for (LocalDate date : m.truth().nodeDates()) {
            assertEquals(m.truth().discountFactor(date), r.curve().discountFactor(date), 1e-11,
                    "market seed " + marketSeed + " node " + date);
        }
    }

    /** Z-spread round trip: spread -> price -> spread, on random bonds and markets. */
    @Property(tries = 300, seed = SEED)
    void zSpreadRoundTrip(@ForAll @LongRange(min = 1, max = Long.MAX_VALUE) long marketSeed,
                          @ForAll @IntRange(min = -300, max = 2000) int spreadBp,
                          @ForAll @IntRange(min = 1, max = 30) int years,
                          @ForAll @IntRange(min = 0, max = 15) int couponPct) {
        Market m = randomMarket(marketSeed);
        DiscountCurve curve = CurveBootstrapper.bootstrap(m.ref(), m.instruments(), HolidayCalendar.weekendsOnly()).curve();
        Bond b = Bond.create("Z", couponPct / 100.0, 100.0, DayCount.ACT_ACT_ICMA, new ScheduleRule(m.ref().minusMonths(3),
                m.ref().plusYears(years), Frequency.SEMI_ANNUAL, StubType.SHORT_FRONT, false,
                BusinessDayConvention.FOLLOWING, false), HolidayCalendar.weekendsOnly());
        SettledBond sb = BondPricer.settle(b, m.ref());
        double s = spreadBp / 10_000.0;
        double p = CurvePricer.dirtyPriceWithSpread(sb, curve, s);
        CurvePricer.ZSpreadResult r = CurvePricer.zSpread(sb, curve, p);
        assertEquals(s, r.spread(), 1e-10, "market seed " + marketSeed);
        assertTrue(r.iterations() <= 20, "iterations " + r.iterations());
    }
}
