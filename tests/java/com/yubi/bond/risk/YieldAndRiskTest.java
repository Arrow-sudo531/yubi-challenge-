package com.yubi.bond.risk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Reference values: QuantLib 1.44 (tests/reference/risk_reference.py / .txt), printed to 12 decimals.
 * QuantLib's basisPointValue is a second-order estimate of the price change for +1bp,
 * {@code -D_mod*P*h + 0.5*C*P*h^2} with h = 1bp. Our DV01 is the first-order price fall
 * {@code -dP/dy * h}, so the check is {@code DV01 - 0.5*C*P*h^2 = -BPV}.
 */
class YieldAndRiskTest {

    static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    static Bond bond(String issue, String maturity, Frequency f, StubType stub, double coupon, DayCount dc) {
        return Bond.create("T", coupon, 100.0, dc, new ScheduleRule(d(issue), d(maturity), f, stub, false,
                BusinessDayConvention.UNADJUSTED, false), HolidayCalendar.weekendsOnly());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        // label, issue, maturity, freq, stub, coupon, dc, settle, clean, yield, macaulay, modified, convexity, qlBpv
        "A 5% semi ICMA,       2024-03-15, 2034-03-15, SEMI_ANNUAL, NONE,        0.05,  ACT_ACT_ICMA,          2026-06-10, 104.909080984206, 0.0425, 6.492332917689, 6.357241535069, 48.440789353766, -0.067419008419",
        "B 6.5% annual 30/360, 2023-01-31, 2033-01-31, ANNUAL,      NONE,        0.065, THIRTY_360_BOND_BASIS, 2025-08-29, 96.539131679489,  0.071,  5.877698644878, 5.488047287467, 40.167460696513, -0.055031961056",
        "C short front ICMA,   2024-04-01, 2026-03-15, SEMI_ANNUAL, SHORT_FRONT, 0.05,  ACT_ACT_ICMA,          2024-06-01, 103.454122127417, 0.03,   1.720731900809, 1.695302365329, 3.780219402443,  -0.017677138130",
        "D long back qtr 365F, 2024-01-15, 2027-02-28, QUARTERLY,   LONG_BACK,   0.04,  ACT_365F,              2025-05-05, 97.424228230356,  0.055,  1.758028028569, 1.734183012152, 3.500155058195,  -0.016931444812",
    })
    void matchesQuantLib(String label, String issue, String maturity, Frequency f, StubType stub, double coupon,
                         DayCount dc, String settle, double clean, double yield, double mac, double mod,
                         double cvx, double qlBpv) {
        SettledBond sb = BondPricer.settle(bond(issue, maturity, f, stub, coupon, dc), d(settle));
        YieldSolver.Result r = YieldSolver.solveFromClean(sb, clean);
        assertEquals(yield, r.yield(), 1e-11, "yield");
        RiskMeasures m = RiskMeasures.at(sb, yield);
        assertEquals(mac, m.macaulayDuration(), 1e-9, "macaulay");
        assertEquals(mod, m.modifiedDuration(), 1e-9, "modified");
        assertEquals(cvx, m.convexity(), 1e-8, "convexity");
        double h = RiskMeasures.ONE_BP;
        assertEquals(-qlBpv, m.dv01() - 0.5 * m.convexity() * m.dirtyPrice() * h * h, 1e-11, "dv01 vs QuantLib BPV");
    }

    @Test
    void zeroCouponDurationIsMaturity() {
        // 5y annual zero on its issue date at 4%: D_mac = 5, D_mod = 5/1.04, C = 5*6/1.04^2.
        Bond z = bond("2024-01-01", "2029-01-01", Frequency.ANNUAL, StubType.NONE, 0.0, DayCount.ACT_ACT_ICMA);
        RiskMeasures m = RiskMeasures.at(BondPricer.settle(z, d("2024-01-01")), 0.04);
        assertEquals(5.0, m.macaulayDuration(), 1e-13);
        assertEquals(5.0 / 1.04, m.modifiedDuration(), 1e-13);
        assertEquals(30.0 / (1.04 * 1.04), m.convexity(), 1e-12);
    }

    @Test
    void parBondMacaulayMatchesClosedForm() {
        // Par bond on a coupon date, n periods, per-period yield r = y/f:
        // D_mac (years) = (1+r)/(r f) * (1 - (1+r)^-n).
        Bond b = bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        RiskMeasures m = RiskMeasures.at(BondPricer.settle(b, d("2024-03-15")), 0.05);
        double r = 0.025;
        double closedForm = (1 + r) / (r * 2) * (1 - Math.pow(1 + r, -20));
        assertEquals(closedForm, m.macaulayDuration(), 1e-12);
        assertEquals(m.macaulayDuration() / 1.025, m.modifiedDuration(), 1e-13);
        assertEquals(m.modifiedDuration() * 100.0 * 1e-4, m.dv01(), 1e-13);
    }

    @Test
    void negativeYieldRoundTrips() {
        SettledBond sb = BondPricer.settle(
                bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.0, DayCount.ACT_ACT_ICMA),
                d("2025-01-10"));
        double p = BondPricer.dirtyPrice(sb, -0.0075);
        assertEquals(-0.0075, YieldSolver.solveFromDirty(sb, p).yield(), 1e-12);
    }

    @Test
    void extremeYieldsNearDomainBoundAndAbove100Percent() {
        SettledBond sb = BondPricer.settle(
                bond("2024-03-15", "2054-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA),
                d("2025-01-10"));
        for (double y : new double[] {-1.5, -0.9, 1.5, 5.0, 40.0}) {
            double p = BondPricer.dirtyPrice(sb, y);
            YieldSolver.Result r = YieldSolver.solveFromDirty(sb, p);
            assertEquals(p, BondPricer.dirtyPrice(sb, r.yield()), Math.max(1e-11, 1e-13 * p), "y=" + y);
        }
    }

    @Test
    void fallsBackToBisectionFromABadGuessAndStillConverges() {
        // Starting at -1.9 (1 + y/f = 0.05) on a 30y bond: the Newton step leaves the bracket.
        SettledBond sb = BondPricer.settle(
                bond("2024-03-15", "2054-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA),
                d("2025-01-10"));
        double target = BondPricer.dirtyPrice(sb, 0.08);
        YieldSolver.Result r = YieldSolver.solveFromDirty(sb, target, -1.9, MonotoneSolver.Config.DEFAULT);
        assertTrue(r.bisectionSteps() > 0, "expected at least one bisection step: " + r);
        assertEquals(0.08, r.yield(), 1e-12);
    }

    /**
     * Regression (found by the round-trip property, seed 20261206): 36y monthly 20% coupon bond at
     * -2.42% yield, 432 flows, price ~ 1500. Rounding noise in the price sum exceeds an absolute 1e-11,
     * and plain Newton took 50 steps from the far side of the bracket. Now: relative tolerance,
     * yield-step tolerance and Newton on ln P.
     */
    @Test
    void longMonthlyHighCouponNegativeYieldRegression() {
        Bond b = Bond.create("R", 0.199999, 100.0, DayCount.THIRTY_360_BOND_BASIS,
                new ScheduleRule(d("1995-01-01"), d("2030-12-29"), Frequency.MONTHLY, StubType.LONG_BACK, false,
                        BusinessDayConvention.FOLLOWING, false), HolidayCalendar.weekendsOnly());
        SettledBond sb = BondPricer.settle(b, d("1995-01-01"));
        assertEquals(432, sb.cashFlows().size());
        double y = -0.02424119;
        double p = BondPricer.dirtyPrice(sb, y);
        YieldSolver.Result r = YieldSolver.solveFromDirty(sb, p);
        assertTrue(r.iterations() <= 20, r.toString());
        assertEquals(y, r.yield(), 1e-13);
    }

    @Test
    void nonConvergenceIsReportedNotSilent() {
        SettledBond sb = BondPricer.settle(
                bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA),
                d("2025-01-10"));
        double target = BondPricer.dirtyPrice(sb, 0.07);
        SolverException e = assertThrows(SolverException.class,
                () -> YieldSolver.solveFromDirty(sb, target, 0.5, new MonotoneSolver.Config(2, 1e-11, 1e-14)));
        assertTrue(e.getMessage().contains("did not converge"));
    }

    @Test
    void unattainablePricesAreRejected() {
        SettledBond sb = BondPricer.settle(
                bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA),
                d("2025-01-10"));
        assertThrows(IllegalArgumentException.class, () -> YieldSolver.solveFromDirty(sb, 0.0));
        assertThrows(IllegalArgumentException.class, () -> YieldSolver.solveFromDirty(sb, -5.0));
        assertThrows(IllegalArgumentException.class, () -> YieldSolver.solveFromDirty(sb, Double.NaN));
        assertThrows(SolverException.class, () -> YieldSolver.solveFromDirty(sb, 1e-300));
    }

    @Test
    void solverConfigIsValidated() {
        assertThrows(IllegalArgumentException.class, () -> new MonotoneSolver.Config(0, 1e-11, 1e-14));
        assertThrows(IllegalArgumentException.class, () -> new MonotoneSolver.Config(10, 0.0, 1e-14));
        assertThrows(IllegalArgumentException.class, () -> new MonotoneSolver.Config(10, 1e-11, -1.0));
    }
}
