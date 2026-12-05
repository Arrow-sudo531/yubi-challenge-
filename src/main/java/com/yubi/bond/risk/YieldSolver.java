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
 * <h2>Algorithm</h2>
 * Bracket deterministically ({@code lo} approaches -f by halving the distance; {@code hi} doubles
 * from 1.0), then run {@link MonotoneSolver}: Newton on ln P inside the bracket with bisection
 * fallback. Starting guess: the coupon rate.
 */
public final class YieldSolver {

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
        return solveFromDirty(sb, targetDirty, Double.NaN, MonotoneSolver.Config.DEFAULT);
    }

    public static Result solveFromClean(SettledBond sb, double targetClean) {
        return solveFromDirty(sb, targetClean + sb.accruedInterest(), Double.NaN, MonotoneSolver.Config.DEFAULT);
    }

    /**
     * @param initialGuess starting yield; NaN means "use the coupon rate"
     */
    public static Result solveFromDirty(SettledBond sb, double targetDirty, double initialGuess,
                                        MonotoneSolver.Config config) {
        if (!Double.isFinite(targetDirty) || targetDirty <= 0.0) {
            throw new IllegalArgumentException("target dirty price must be finite and positive; got " + targetDirty);
        }
        int f = sb.frequency();

        // Bracket. P is strictly decreasing in y.
        double lo = 0.0;
        if (!(BondPricer.dirtyPrice(sb, lo) > targetDirty)) {
            boolean found = false;
            for (int k = 1; k <= BRACKET_STEPS && !found; k++) {
                lo = -f * (1.0 - StrictMath.pow(0.5, k)); // -f/2, -3f/4, ... -> -f
                found = BondPricer.dirtyPrice(sb, lo) > targetDirty;
            }
            if (!found) {
                throw new SolverException("price " + targetDirty + " is above every attainable price; "
                        + "no yield with 1 + y/f > 0 reproduces it");
            }
        }
        double hi = 1.0;
        boolean found = BondPricer.dirtyPrice(sb, hi) < targetDirty;
        for (int k = 0; k < BRACKET_STEPS && !found; k++) {
            hi *= 2.0;
            found = BondPricer.dirtyPrice(sb, hi) < targetDirty;
        }
        if (!found) {
            throw new SolverException("price " + targetDirty + " is below the price at yield " + hi
                    + "; no finite yield reproduces it");
        }
        // Here lo <= 0 < 1 <= hi and P(lo) > target > P(hi).

        double guess = Double.isNaN(initialGuess) ? sb.bond().couponRate() : initialGuess;
        MonotoneSolver.Result r = MonotoneSolver.solve(y -> {
            BondPricer.PriceDerivatives pd = BondPricer.priceDerivatives(sb, y);
            return new MonotoneSolver.ValueAndSlope(pd.dirty(), pd.firstDeriv());
        }, targetDirty, lo, hi, guess, config);
        return new Result(r.x(), r.iterations(), r.newtonSteps(), r.bisectionSteps(), r.residual());
    }
}
