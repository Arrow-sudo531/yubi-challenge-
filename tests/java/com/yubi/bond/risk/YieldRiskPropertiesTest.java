package com.yubi.bond.risk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.SettledBond;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.Scale;

/** Round-trip and risk properties on random valid bonds (fixed seed, printed by jqwik). */
class YieldRiskPropertiesTest {

    static final String SEED = "20261206";

    /**
     * price -> yield -> price round-trips. Stated tolerance (per 100 face):
     * |P(solved y) - P| <= 1e-11 * max(1, P/100) + 2 * |dP/dy| * 1e-14, i.e. the solver's price
     * tolerance (scaled with price level, as rounding noise is) or its 1e-14 yield-step tolerance.
     * The yield is recovered to within that tolerance / |dP/dy|, checked with a 10x margin.
     * At most 20 iterations.
     */
    @Property(tries = 3000, seed = SEED)
    void priceYieldPriceRoundTrip(@ForAll("settledBonds") SettledBond sb,
                                  @ForAll @Scale(8) @DoubleRange(min = -0.05, max = 0.60) double y) {
        double p = BondPricer.dirtyPrice(sb, y);
        YieldSolver.Result r = YieldSolver.solveFromDirty(sb, p);
        double slope = Math.abs(BondPricer.priceDerivatives(sb, y).firstDeriv());
        double tol = 1e-11 * Math.max(1.0, p / 100.0) + 2 * slope * 1e-14;
        assertEquals(p, BondPricer.dirtyPrice(sb, r.yield()), tol, "price round trip; " + r);
        assertEquals(y, r.yield(), Math.max(1e-12, 10 * tol / slope), "yield; " + r);
        assertTrue(r.iterations() <= 20, "iterations " + r);
    }

    /** Analytic derivatives agree with central finite differences. */
    @Property(tries = 2000, seed = SEED)
    void durationAndConvexityMatchFiniteDifferences(@ForAll("settledBonds") SettledBond sb,
                                                    @ForAll @Scale(8) @DoubleRange(min = -0.02, max = 0.30) double y) {
        RiskMeasures m = RiskMeasures.at(sb, y);
        double h = 1e-5;
        double up = BondPricer.dirtyPrice(sb, y + h);
        double down = BondPricer.dirtyPrice(sb, y - h);
        double p = m.dirtyPrice();
        double fdModified = -(up - down) / (2 * h * p);
        double fdConvexity = (up - 2 * p + down) / (h * h * p);
        assertEquals(fdModified, m.modifiedDuration(), 1e-6 * Math.max(1, m.modifiedDuration()));
        assertEquals(fdConvexity, m.convexity(), 1e-3 * Math.max(1, m.convexity()));
        // Identities.
        assertEquals(m.macaulayDuration() / (1 + y / sb.frequency()), m.modifiedDuration(),
                1e-12 * Math.max(1, m.modifiedDuration()));
        assertEquals(m.modifiedDuration() * p * 1e-4, m.dv01(), 1e-12 * Math.max(1, m.dv01()));
        assertTrue(m.macaulayDuration() > 0 && m.convexity() > 0 && m.dv01() > 0);
    }

    @Provide
    Arbitrary<SettledBond> settledBonds() {
        LocalDate base = LocalDate.of(1995, 1, 1);
        Arbitrary<Integer> issueOffset = Arbitraries.integers().between(0, 10000);
        Arbitrary<Integer> termDays = Arbitraries.integers().between(30, 365 * 40);
        Arbitrary<Frequency> freq = Arbitraries.of(Frequency.values());
        Arbitrary<StubType> stub = Arbitraries.of(StubType.SHORT_FRONT, StubType.LONG_FRONT,
                StubType.SHORT_BACK, StubType.LONG_BACK);
        Arbitrary<Double> coupon = Arbitraries.oneOf(Arbitraries.just(0.0),
                Arbitraries.doubles().between(0.0001, 0.20).ofScale(6));
        Arbitrary<DayCount> dc = Arbitraries.of(DayCount.values());
        Arbitrary<Double> where = Arbitraries.doubles().between(0.0, 0.999).ofScale(6);
        return Combinators.combine(issueOffset, termDays, freq, stub, coupon, dc, where)
                .as((io, td, f, st, c, d, w) -> {
                    LocalDate issue = base.plusDays(io);
                    Bond b = Bond.create("R", c, 100.0, d, new ScheduleRule(issue, issue.plusDays(td), f, st, false,
                            BusinessDayConvention.FOLLOWING, false), HolidayCalendar.weekendsOnly());
                    LocalDate settle = issue.plusDays((long) Math.floor(w * td));
                    return BondPricer.settle(b, settle);
                });
    }
}
