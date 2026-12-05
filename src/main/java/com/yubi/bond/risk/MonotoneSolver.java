package com.yubi.bond.risk;

/**
 * Solves {@code F(x) = target} for a positive, continuous, strictly decreasing F, given a bracket
 * {@code lo < hi} with {@code F(lo) > target > F(hi)}. Used for yield (F = price in yield) and
 * Z-spread (F = price in spread) and the curve bootstrap.
 *
 * <p>Each iteration evaluates F and F' once and shrinks the bracket using the sign of
 * {@code F - target}. The step is Newton's method applied to {@code ln F(x) - ln target}:
 * {@code x -= (ln F - ln target) * F / F'}. Bond prices are close to exponential in rate-like
 * variables, so ln F is close to linear and this converges in a few steps even from far away; near
 * the root it is ordinary Newton (quadratic). A step that would leave the bracket is replaced by
 * bisection, so the method cannot diverge.
 *
 * <p>Converged when {@code |F - target| <= priceTolerance * max(1, target/100)} (per 100 face, scaled
 * because rounding noise in a cash-flow sum scales with its size), or when a step moves x by at most
 * {@code xTolerance}. Otherwise, after {@code maxIterations}, throws {@link SolverException}.
 * Deterministic: no randomness, fixed evaluation order.
 */
public final class MonotoneSolver {

    /** F and dF/dx at a point. */
    public record ValueAndSlope(double value, double slope) {
    }

    /** A function evaluated together with its derivative (one pass over the cash flows). */
    @FunctionalInterface
    public interface Function {
        ValueAndSlope evaluate(double x);
    }

    /**
     * @param maxIterations  iteration cap (Newton + bisection steps)
     * @param priceTolerance tolerance on F per 100 face; scaled by max(1, target/100)
     * @param xTolerance     stop when a step changes x by at most this (1e-14 = 1e-10 bp for rates)
     */
    public record Config(int maxIterations, double priceTolerance, double xTolerance) {
        public static final Config DEFAULT = new Config(100, 1e-11, 1e-14);

        public Config {
            if (maxIterations < 1) {
                throw new IllegalArgumentException("maxIterations must be >= 1");
            }
            if (!(priceTolerance > 0)) {
                throw new IllegalArgumentException("priceTolerance must be > 0");
            }
            if (!(xTolerance > 0)) {
                throw new IllegalArgumentException("xTolerance must be > 0");
            }
        }
    }

    /**
     * @param x              solution
     * @param iterations     total iterations
     * @param newtonSteps    iterations that took a Newton step
     * @param bisectionSteps iterations that fell back to bisection
     * @param residual       {@code F(x) - target}
     */
    public record Result(double x, int iterations, int newtonSteps, int bisectionSteps, double residual) {
    }

    private MonotoneSolver() {
    }

    public static Result solve(Function fn, double target, double lo, double hi, double guess, Config config) {
        double tolerance = config.priceTolerance() * Math.max(1.0, target / 100.0);
        double logTarget = StrictMath.log(target);
        double x = (guess > lo && guess < hi) ? guess : 0.5 * (lo + hi);
        int newton = 0;
        int bisection = 0;
        boolean lastStepTiny = false;
        for (int iter = 1; iter <= config.maxIterations(); iter++) {
            ValueAndSlope vs = fn.evaluate(x);
            double g = vs.value() - target;
            if (Math.abs(g) <= tolerance || lastStepTiny) {
                return new Result(x, iter, newton, bisection, g);
            }
            if (g > 0) {
                lo = x;
            } else {
                hi = x;
            }
            double next = x - (StrictMath.log(vs.value()) - logTarget) * vs.value() / vs.slope();
            if (next > lo && next < hi && Double.isFinite(next)) {
                newton++;
            } else {
                next = 0.5 * (lo + hi);
                bisection++;
            }
            if (next <= lo || next >= hi) {
                // Bracket at double-precision resolution: x is as accurate as doubles allow.
                return new Result(x, iter, newton, bisection, g);
            }
            lastStepTiny = Math.abs(next - x) <= config.xTolerance();
            x = next;
        }
        throw new SolverException("did not converge in " + config.maxIterations() + " iterations "
                + "(bracket [" + lo + ", " + hi + "], last x " + x + ")");
    }
}
