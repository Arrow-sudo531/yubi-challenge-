package com.yubi.bond.curve;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.CashFlow;
import com.yubi.bond.risk.MonotoneSolver;
import com.yubi.bond.risk.SolverException;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Sequential bootstrap of a log-linear discount curve from deposits and par bonds.
 *
 * <p>Instruments are sorted by node date (ties rejected) and solved one at a time, left to right.
 * Each instrument adds one node at its last payment date; its cash flows all fall on or before that
 * node, so later nodes never change its price. That is why the curve reprices every input exactly
 * (up to solver tolerance), which {@link Result#maxAbsRepricingError()} reports and the tests check.
 *
 * <ul>
 *   <li>Deposit: closed form, {@code DF = 1 / (1 + r * tau)}.</li>
 *   <li>Par bond: coupon dates before the previous node use the curve built so far; dates after it
 *       depend on the unknown node through log-linear interpolation. Writing the new segment's flat
 *       forward rate as {@code f}, {@code DF(t) = DF_prev * exp(-f (t - t_prev))}, so the bond's PV is
 *       strictly decreasing in f and has an analytic derivative. Solved with {@link MonotoneSolver}
 *       for PV = 100.</li>
 * </ul>
 */
public final class CurveBootstrapper {

    /** Per-instrument audit line. */
    public record Node(String instrumentId, String type, LocalDate nodeDate, double discountFactor,
                       double zeroRate, double repricingError) {
    }

    /**
     * @param curve                the bootstrapped curve
     * @param nodes                one audit line per input instrument, in node order
     * @param maxAbsRepricingError max |model - market| over inputs (rate for deposits, price per 100 for bonds)
     */
    public record Result(DiscountCurve curve, List<Node> nodes, double maxAbsRepricingError) {
        public Result {
            nodes = List.copyOf(nodes);
        }
    }

    private record Prepared(CurveInstrument instrument, LocalDate nodeDate, List<CashFlow> flows) {
    }

    private CurveBootstrapper() {
    }

    public static Result bootstrap(LocalDate referenceDate, List<? extends CurveInstrument> instruments,
                                   HolidayCalendar calendar) {
        Objects.requireNonNull(referenceDate, "referenceDate");
        Objects.requireNonNull(calendar, "calendar");
        if (instruments == null || instruments.isEmpty()) {
            throw new IllegalArgumentException("curve needs at least one instrument");
        }
        List<Prepared> prepared = new ArrayList<>();
        for (CurveInstrument inst : instruments) {
            prepared.add(prepare(referenceDate, inst, calendar));
        }
        prepared.sort(Comparator.comparing(Prepared::nodeDate).thenComparing(p -> p.instrument().id()));
        for (int i = 1; i < prepared.size(); i++) {
            if (prepared.get(i).nodeDate().equals(prepared.get(i - 1).nodeDate())) {
                throw new IllegalArgumentException("instruments " + prepared.get(i - 1).instrument().id() + " and "
                        + prepared.get(i).instrument().id() + " both end on " + prepared.get(i).nodeDate()
                        + "; one node per date");
            }
        }

        List<LocalDate> dates = new ArrayList<>();
        List<Double> dfs = new ArrayList<>();
        for (Prepared p : prepared) {
            double df = switch (p.instrument()) {
                case CurveInstrument.Deposit dep -> depositDf(referenceDate, dep);
                case CurveInstrument.ParBond pb -> solveParBondDf(referenceDate, pb, p, dates, dfs);
            };
            dates.add(p.nodeDate());
            dfs.add(df);
        }
        DiscountCurve curve = DiscountCurve.of(referenceDate, dates, dfs);

        List<Node> nodes = new ArrayList<>();
        double maxErr = 0.0;
        for (Prepared p : prepared) {
            double err = repricingError(curve, p);
            maxErr = Math.max(maxErr, Math.abs(err));
            String type = p.instrument() instanceof CurveInstrument.Deposit ? "DEPOSIT" : "PAR_BOND";
            nodes.add(new Node(p.instrument().id(), type, p.nodeDate(), curve.discountFactor(p.nodeDate()),
                    curve.zeroRate(p.nodeDate()), err));
        }
        return new Result(curve, nodes, maxErr);
    }

    private static Prepared prepare(LocalDate ref, CurveInstrument inst, HolidayCalendar calendar) {
        if (!inst.maturity().isAfter(ref)) {
            throw new IllegalArgumentException("instrument " + inst.id() + " matures on " + inst.maturity()
                    + ", not after the reference date " + ref);
        }
        return switch (inst) {
            case CurveInstrument.Deposit dep -> new Prepared(dep, dep.maturity(), List.of());
            case CurveInstrument.ParBond pb -> {
                Bond bond = Bond.create(pb.id(), pb.couponRate(), 100.0, pb.dayCount(),
                        new ScheduleRule(ref, pb.maturity(), pb.frequency(), StubType.SHORT_FRONT, false,
                                pb.paymentConvention(), false), calendar);
                List<CashFlow> flows = BondPricer.allCashFlows(bond);
                LocalDate node = flows.stream().map(CashFlow::paymentDate).max(Comparator.naturalOrder()).orElseThrow();
                yield new Prepared(pb, node, List.copyOf(flows));
            }
        };
    }

    private static double depositDf(LocalDate ref, CurveInstrument.Deposit dep) {
        double tau = dep.dayCount().yearFraction(ref, dep.maturity());
        double growth = 1.0 + dep.rate() * tau;
        if (!(growth > 0.0)) {
            throw new IllegalArgumentException("deposit " + dep.id() + ": 1 + r * tau must be positive; got " + growth);
        }
        return 1.0 / growth;
    }

    private static double solveParBondDf(LocalDate ref, CurveInstrument.ParBond pb, Prepared p,
                                         List<LocalDate> dates, List<Double> dfs) {
        double tPrev = dates.isEmpty() ? 0.0 : DiscountCurve.timeBetween(ref, dates.get(dates.size() - 1));
        double logDfPrev = dfs.isEmpty() ? 0.0 : StrictMath.log(dfs.get(dfs.size() - 1));
        DiscountCurve known = dates.isEmpty() ? null : DiscountCurve.of(ref, dates, dfs);

        // Split flows: fixed PV (on or before the previous node) and flows in the new segment.
        double fixedPv = 0.0;
        List<double[]> newSegment = new ArrayList<>(); // {amount, t - tPrev}
        for (CashFlow cf : p.flows()) {
            double t = DiscountCurve.timeBetween(ref, cf.paymentDate());
            if (t <= tPrev) {
                fixedPv += cf.amount() * (known == null ? 1.0 : StrictMath.exp(known.logDiscountFactor(t)));
            } else {
                newSegment.add(new double[] {cf.amount(), t - tPrev});
            }
        }
        double fixed = fixedPv;
        MonotoneSolver.Function pv = f -> {
            double value = fixed;
            double slope = 0.0;
            for (double[] a : newSegment) {
                double v = a[0] * StrictMath.exp(logDfPrev - f * a[1]);
                value += v;
                slope -= a[1] * v;
            }
            return new MonotoneSolver.ValueAndSlope(value, slope);
        };
        double target = 100.0;
        double lo = -0.05;
        double hi = 0.05;
        for (int k = 0; k < 40 && !(pv.evaluate(lo).value() > target); k++) {
            lo *= 2.0;
        }
        for (int k = 0; k < 40 && !(pv.evaluate(hi).value() < target); k++) {
            hi *= 2.0;
        }
        if (!(pv.evaluate(lo).value() > target) || !(pv.evaluate(hi).value() < target)) {
            throw new SolverException("par bond " + pb.id() + ": no forward rate reprices it at par "
                    + "(check the coupon and the earlier instruments)");
        }
        double f = MonotoneSolver.solve(pv, target, lo, hi, pb.couponRate(),
                new MonotoneSolver.Config(100, 1e-12, 1e-16)).x();
        double tNode = DiscountCurve.timeBetween(ref, p.nodeDate());
        return StrictMath.exp(logDfPrev - f * (tNode - tPrev));
    }

    /** Model minus market: rate for deposits, price per 100 for par bonds. */
    private static double repricingError(DiscountCurve curve, Prepared p) {
        return switch (p.instrument()) {
            case CurveInstrument.Deposit dep -> {
                double tau = dep.dayCount().yearFraction(curve.referenceDate(), dep.maturity());
                double impliedRate = (1.0 / curve.discountFactor(dep.maturity()) - 1.0) / tau;
                yield impliedRate - dep.rate();
            }
            case CurveInstrument.ParBond pb -> {
                double pvSum = 0.0;
                for (CashFlow cf : p.flows()) {
                    pvSum += cf.amount() * curve.discountFactor(cf.paymentDate());
                }
                yield pvSum - 100.0;
            }
        };
    }
}
