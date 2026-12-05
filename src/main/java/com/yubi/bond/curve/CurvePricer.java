package com.yubi.bond.curve;

import com.yubi.bond.pricing.CashFlow;
import com.yubi.bond.pricing.SettledBond;
import com.yubi.bond.risk.MonotoneSolver;
import com.yubi.bond.risk.SolverException;
import java.util.List;

/**
 * Prices a settled bond off a discount curve, and solves the Z-spread.
 *
 * <h2>Conventions</h2>
 * <ul>
 *   <li>Cash flows are discounted at their actual (business-day-adjusted) payment dates and the PV is
 *       moved to the settlement date: {@code P = sum CF_i DF(pay_i) / DF(settlement)}.</li>
 *   <li><b>Z-spread</b> s is a constant added to the continuously compounded zero rate:
 *       {@code DF_s(t) = DF(t) exp(-s t)}. Hence
 *       {@code P(s) = sum CF_i DF(pay_i)/DF(settle) * exp(-s (t_i - t_settle))}, strictly decreasing in s.
 *       Same definition as QuantLib's {@code BondFunctions.zSpread} with continuous compounding.</li>
 *   <li>Settlement must not be before the curve reference date.</li>
 * </ul>
 */
public final class CurvePricer {

    private CurvePricer() {
    }

    /** Dirty price per 100 face from the curve (zero spread). */
    public static double dirtyPrice(SettledBond sb, DiscountCurve curve) {
        return dirtyPriceWithSpread(sb, curve, 0.0);
    }

    /** Dirty price per 100 face with Z-spread {@code s} (decimal, continuous). */
    public static double dirtyPriceWithSpread(SettledBond sb, DiscountCurve curve, double s) {
        return evaluate(prepare(sb, curve), s).value();
    }

    /**
     * @param spread     Z-spread (decimal, continuously compounded)
     * @param iterations solver iterations
     */
    public record ZSpreadResult(double spread, int iterations) {
    }

    /** Z-spread that reproduces {@code targetDirty} (per 100 face). */
    public static ZSpreadResult zSpread(SettledBond sb, DiscountCurve curve, double targetDirty) {
        if (!Double.isFinite(targetDirty) || targetDirty <= 0.0) {
            throw new IllegalArgumentException("target dirty price must be finite and positive; got " + targetDirty);
        }
        double[][] flows = prepare(sb, curve);
        MonotoneSolver.Function fn = s -> evaluate(flows, s);
        double lo = -0.01;
        double hi = 0.01;
        for (int k = 0; k < 12 && !(fn.evaluate(lo).value() > targetDirty); k++) {
            lo *= 2.0; // down to about -40 (i.e. -4000%)
        }
        for (int k = 0; k < 12 && !(fn.evaluate(hi).value() < targetDirty); k++) {
            hi *= 2.0;
        }
        if (!(fn.evaluate(lo).value() > targetDirty) || !(fn.evaluate(hi).value() < targetDirty)) {
            throw new SolverException("no Z-spread in [" + lo + ", " + hi + "] reproduces dirty price " + targetDirty);
        }
        MonotoneSolver.Result r = MonotoneSolver.solve(fn, targetDirty, lo, hi, 0.0, MonotoneSolver.Config.DEFAULT);
        return new ZSpreadResult(r.x(), r.iterations());
    }

    /** Z-spread from a clean price. */
    public static ZSpreadResult zSpreadFromClean(SettledBond sb, DiscountCurve curve, double targetClean) {
        return zSpread(sb, curve, targetClean + sb.accruedInterest());
    }

    /** Per flow: {CF * DF(pay)/DF(settle), t_pay - t_settle}. Computed once per (bond, curve). */
    private static double[][] prepare(SettledBond sb, DiscountCurve curve) {
        double tSettle = curve.time(sb.settlement());
        double logDfSettle = curve.logDiscountFactor(tSettle);
        List<CashFlow> cfs = sb.cashFlows();
        double[][] out = new double[cfs.size()][];
        for (int i = 0; i < cfs.size(); i++) {
            CashFlow cf = cfs.get(i);
            double t = curve.time(cf.paymentDate());
            double pv = cf.amount() * StrictMath.exp(curve.logDiscountFactor(t) - logDfSettle);
            out[i] = new double[] {pv, t - tSettle};
        }
        return out;
    }

    private static MonotoneSolver.ValueAndSlope evaluate(double[][] flows, double s) {
        double value = 0.0;
        double slope = 0.0;
        for (double[] f : flows) {
            double v = f[0] * StrictMath.exp(-s * f[1]);
            value += v;
            slope -= f[1] * v;
        }
        return new MonotoneSolver.ValueAndSlope(value, slope);
    }
}
