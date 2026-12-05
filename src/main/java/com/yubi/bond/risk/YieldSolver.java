package com.yubi.bond.risk;

import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.SettledBond;

/**
 * Solves {@code P(y) = target} for the yield, where P is the dirty price under the street convention
 * of {@link BondPricer}.
 *
 * <h2>Why a root always exists and is unique</h2>
 * Every remaining cash flow is positive with time {@code t_i > 0}, so P is continuous and strictly
 * decreasing on the domain {@code y > -f}, with {@code P -> +inf} as {@code y -> -f} and
 * {@code P -> 0} as {@code y -> +inf}. Hence any target in (0, inf) has exactly one root.
 *
 * <h2>Algorithm (safeguarded Newton on log price)</h2>
 * <ol>
 *   <li>Bracket: find {@code lo < hi} with {@code P(lo) > target > P(hi)}; lo approaches -f by
 *       halving the distance, hi doubles from 1.0. Deterministic sequence, no randomness.</li>
 *   <li>Iterate from the initial guess. Each step evaluates P and P' in one pass and shrinks the
 *       bracket using the sign of {@code P - target}. The step is Newton's method applied to
 *       {@code h(y) = ln P(y) - ln target}: {@code y -= (ln P - ln target) * P / P'}. ln P is close to
 *       linear in y (slope = -modified duration), so this converges in a few steps even from far away,
 *       where P itself grows exponentially and plain Newton crawls. Near the root it equals plain
 *       Newton (quadratic convergence). The step is taken only if it lands strictly inside the
 *       bracket; otherwise bisect. The bracket keeps shrinking, so the method cannot diverge.</li>
 *   <li>Converged when {@code |P - target| <= priceTolerance * max(1, target/100)} (per 100 face,
 *       scaled with the price level because rounding noise in the cash-flow sum scales with it), or
 *       when a step moves y by at most {@code yieldTolerance} (then y is accurate to that, and the
 *       price residual is at most about {@code |P'| * yieldTolerance}). Otherwise, after
 *       {@code maxIterations}, throw {@link SolverException}.</li>
 * </ol>
 */
public final class YieldSolver {

    /**
     * @param maxIterations  iteration cap (Newton + bisection steps)
     * @param priceTolerance tolerance on dirty price per 100 face; scaled by max(1, target/100)
     * @param yieldTolerance stop when a step changes the yield by at most this (decimal; 1e-14 = 1e-10 bp)
     */
    public record Config(int maxIterations, double priceTolerance, double yieldTolerance) {
        public static final Config DEFAULT = new Config(100, 1e-11, 1e-14);

        public Config {
            if (maxIterations < 1) {
                throw new IllegalArgumentException("maxIterations must be >= 1");
            }
            if (!(priceTolerance > 0)) {
                throw new IllegalArgumentException("priceTolerance must be > 0");
            }
            if (!(yieldTolerance > 0)) {
                throw new IllegalArgumentException("yieldTolerance must be > 0");
            }
        }
    }

    /**
     * @param yield          solved yield (decimal, compounded at the coupon frequency)
     * @param iterations     total iterations
     * @param newtonSteps    iterations that took a Newton step
     * @param bisectionSteps iterations that fell back to bisection
     * @param residual       {@code P(yield) - target}
     */
    public record Result(double yield, int iterations, int newtonSteps, int bisectionSteps, double residual) {
    }

    private static final int BRACKET_STEPS = 60;

    private YieldSolver() {
    }

    public static Result solveFromDirty(SettledBond sb, double targetDirty) {
        return solveFromDirty(sb, targetDirty, Double.NaN, Config.DEFAULT);
    }

    public static Result solveFromClean(SettledBond sb, double targetClean) {
        return solveFromDirty(sb, targetClean + sb.accruedInterest(), Double.NaN, Config.DEFAULT);
    }

    /**
     * @param initialGuess starting yield; NaN means "use the coupon rate"
     */
    public static Result solveFromDirty(SettledBond sb, double targetDirty, double initialGuess, Config config) {
        if (!Double.isFinite(targetDirty) || targetDirty <= 0.0) {
            throw new IllegalArgumentException("target dirty price must be finite and positive; got " + targetDirty);
        }
        int f = sb.frequency();

        // 1. Bracket. g(y) = P(y) - target is strictly decreasing.
        double lo = 0.0;
        if (!(price(sb, lo) > targetDirty)) {
            boolean found = false;
            for (int k = 1; k <= BRACKET_STEPS && !found; k++) {
                lo = -f * (1.0 - StrictMath.pow(0.5, k)); // -f/2, -3f/4, ... -> -f
                found = price(sb, lo) > targetDirty;
            }
            if (!found) {
                throw new SolverException("price " + targetDirty + " is above every attainable price; "
                        + "no yield with 1 + y/f > 0 reproduces it");
            }
        }
        double hi = 1.0;
        boolean found = price(sb, hi) < targetDirty;
        for (int k = 0; k < BRACKET_STEPS && !found; k++) {
            hi *= 2.0;
            found = price(sb, hi) < targetDirty;
        }
        if (!found) {
            throw new SolverException("price " + targetDirty + " is below the price at yield " + hi
                    + "; no finite yield reproduces it");
        }
        // Here lo <= 0 < 1 <= hi and P(lo) > target > P(hi).

        // 2. Safeguarded Newton.
        double tolerance = config.priceTolerance() * Math.max(1.0, targetDirty / 100.0);
        double guess = Double.isNaN(initialGuess) ? sb.bond().couponRate() : initialGuess;
        double y = (guess > lo && guess < hi) ? guess : 0.5 * (lo + hi);
        double logTarget = StrictMath.log(targetDirty);
        int newton = 0;
        int bisection = 0;
        boolean lastStepTiny = false;
        for (int iter = 1; iter <= config.maxIterations(); iter++) {
            BondPricer.PriceDerivatives pd = BondPricer.priceDerivatives(sb, y);
            double g = pd.dirty() - targetDirty;
            if (Math.abs(g) <= tolerance || lastStepTiny) {
                return new Result(y, iter, newton, bisection, g);
            }
            if (g > 0) {
                lo = y;
            } else {
                hi = y;
            }
            double next = y - (StrictMath.log(pd.dirty()) - logTarget) * pd.dirty() / pd.firstDeriv();
            if (next > lo && next < hi && Double.isFinite(next)) {
                newton++;
            } else {
                next = 0.5 * (lo + hi);
                bisection++;
            }
            if (next <= lo || next >= hi) {
                // Bracket at double-precision resolution: y is as accurate as doubles allow.
                return new Result(y, iter, newton, bisection, g);
            }
            lastStepTiny = Math.abs(next - y) <= config.yieldTolerance();
            y = next;
        }
        throw new SolverException("yield did not converge in " + config.maxIterations() + " iterations "
                + "(bracket [" + lo + ", " + hi + "], last y " + y + ")");
    }

    private static double price(SettledBond sb, double y) {
        return BondPricer.dirtyPrice(sb, y);
    }
}
