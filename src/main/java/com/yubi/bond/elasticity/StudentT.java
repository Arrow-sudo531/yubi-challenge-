package com.yubi.bond.elasticity;

/**
 * Student's t distribution: CDF and quantile, computed (no lookup tables) and deterministic
 * ({@link StrictMath} only, fixed iteration counts).
 *
 * <ul>
 *   <li>CDF for t >= 0: {@code F(t) = 1 - I_x(nu/2, 1/2) / 2} with {@code x = nu / (nu + t^2)}, where I is
 *       the regularized incomplete beta function (continued fraction, modified Lentz; Numerical
 *       Recipes 3rd ed., section 6.4). Symmetric for t < 0. {@code 1 - x} is passed separately as
 *       {@code t^2 / (nu + t^2)}: forming it by subtraction loses about log10(nu) digits for large nu.</li>
 *   <li>ln Gamma by the Lanczos approximation (g = 7, n = 9 coefficients), relative error about 1e-15.
 *       For a >= 100, {@code ln Gamma(a + 1/2) - ln Gamma(a)} uses the asymptotic series
 *       {@code ln a / 2 - 1/(8a) + 1/(192 a^3) - 1/(640 a^5)} instead of subtracting two huge
 *       numbers (next term is O(a^-7): below 1e-17 at a = 100; coefficients checked against mpmath).</li>
 *   <li>In the prefactor {@code x^a y^b}, ln x and ln y are taken with log1p of the accurately known
 *       complement, because a (= nu/2) can be huge and multiplies any rounding in ln x.</li>
 *   <li>Quantile by bisection on the monotone CDF to full double precision (bracket doubles until it
 *       contains the root).</li>
 * </ul>
 *
 * <p><b>Measured accuracy</b> of the 97.5% quantile against mpmath at 50 digits (enforced by tests):
 * relative error at most 5e-15 (a few ulps) for nu up to 1,000; 1e-13 at 1e4; 5e-12 up to 1e6; 5e-9 at 1e9. The loss
 * for very large nu comes from the incomplete-beta continued fraction near the distribution's mean
 * (it needs about sqrt(nu) terms). For the elasticity interval (nu = n - 2), an error of 5e-12 at a
 * million observations moves the interval end by about 1e-12 standard errors, which is negligible
 * next to sampling uncertainty. A normal-quantile asymptotic expansion would fix it if ever needed.
 */
public final class StudentT {

    private static final double[] LANCZOS = {
        0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6,
        1.5056327351493116e-7};

    private StudentT() {
    }

    /** P(T <= t) for {@code nu > 0} degrees of freedom. */
    public static double cdf(double t, double nu) {
        if (!(nu > 0) || Double.isNaN(t)) {
            throw new IllegalArgumentException("need nu > 0 and t not NaN");
        }
        if (Double.isInfinite(t)) {
            return t > 0 ? 1.0 : 0.0;
        }
        double x = nu / (nu + t * t);
        double oneMinusX = (t * t) / (nu + t * t);
        double a = nu / 2.0;
        double logBeta = LOG_GAMMA_HALF - logGammaHalfRatio(a); // ln B(a, 1/2)
        double tail = 0.5 * regularizedIncompleteBeta(x, oneMinusX, a, 0.5, logBeta);
        return t >= 0 ? 1.0 - tail : tail;
    }

    /** t such that P(T <= t) = p, for 0 < p < 1. */
    public static double quantile(double p, double nu) {
        if (!(p > 0 && p < 1) || !(nu > 0)) {
            throw new IllegalArgumentException("need 0 < p < 1 and nu > 0; got p=" + p + ", nu=" + nu);
        }
        if (p < 0.5) {
            return -quantile(1.0 - p, nu);
        }
        if (p == 0.5) {
            return 0.0;
        }
        double lo = 0.0;
        double hi = 1.0;
        while (cdf(hi, nu) < p) {
            lo = hi;
            hi *= 2.0;
        }
        for (int i = 0; i < 200; i++) {
            double mid = 0.5 * (lo + hi);
            if (mid == lo || mid == hi) {
                break;
            }
            if (cdf(mid, nu) < p) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return 0.5 * (lo + hi);
    }

    /** ln Gamma(1/2) = ln(sqrt(pi)). */
    private static final double LOG_GAMMA_HALF = 0.5 * StrictMath.log(Math.PI);

    /** ln Gamma(a + 1/2) - ln Gamma(a), accurate for all a > 0 (series for large a). */
    static double logGammaHalfRatio(double a) {
        if (a >= 100.0) {
            double inv = 1.0 / a;
            double inv2 = inv * inv;
            return 0.5 * StrictMath.log(a) - inv / 8.0 + inv * inv2 / 192.0 - inv * inv2 * inv2 / 640.0;
        }
        return logGamma(a + 0.5) - logGamma(a);
    }

    /** ln Gamma(x) for x > 0 (Lanczos). */
    static double logGamma(double x) {
        if (x < 0.5) {
            // Reflection: Gamma(x) Gamma(1-x) = pi / sin(pi x)
            return StrictMath.log(Math.PI / StrictMath.sin(Math.PI * x)) - logGamma(1.0 - x);
        }
        double z = x - 1.0;
        double a = LANCZOS[0];
        double t = z + 7.5;
        for (int i = 1; i < LANCZOS.length; i++) {
            a += LANCZOS[i] / (z + i);
        }
        return 0.5 * StrictMath.log(2 * Math.PI) + (z + 0.5) * StrictMath.log(t) - t + StrictMath.log(a);
    }

    /** Regularized incomplete beta I_x(a, b), 0 <= x <= 1 (general a, b). */
    static double regularizedIncompleteBeta(double x, double a, double b) {
        return regularizedIncompleteBeta(x, 1.0 - x, a, b, logGamma(a) + logGamma(b) - logGamma(a + b));
    }

    /**
     * I_x(a, b) given {@code y = 1 - x} computed accurately by the caller and {@code logBeta = ln B(a, b)}.
     */
    static double regularizedIncompleteBeta(double x, double y, double a, double b, double logBeta) {
        if (x <= 0.0) {
            return 0.0;
        }
        if (y <= 0.0) {
            return 1.0;
        }
        double lnX = y < 0.5 ? StrictMath.log1p(-y) : StrictMath.log(x);
        double lnY = x < 0.5 ? StrictMath.log1p(-x) : StrictMath.log(y);
        double front = StrictMath.exp(a * lnX + b * lnY - logBeta);
        // The continued fraction converges fast for x < (a+1)/(a+b+2); otherwise use symmetry.
        if (x < (a + 1.0) / (a + b + 2.0)) {
            return front * betaContinuedFraction(x, a, b) / a;
        }
        return 1.0 - front * betaContinuedFraction(y, b, a) / b;
    }

    private static double betaContinuedFraction(double x, double a, double b) {
        final double tiny = 1e-300;
        final double eps = 1e-16;
        double qab = a + b;
        double qap = a + 1.0;
        double qam = a - 1.0;
        double c = 1.0;
        double d = 1.0 - qab * x / qap;
        if (Math.abs(d) < tiny) {
            d = tiny;
        }
        d = 1.0 / d;
        double h = d;
        for (int m = 1; m <= 10_000; m++) {
            int m2 = 2 * m;
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < tiny) {
                d = tiny;
            }
            c = 1.0 + aa / c;
            if (Math.abs(c) < tiny) {
                c = tiny;
            }
            d = 1.0 / d;
            h *= d * c;
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1.0 + aa * d;
            if (Math.abs(d) < tiny) {
                d = tiny;
            }
            c = 1.0 + aa / c;
            if (Math.abs(c) < tiny) {
                c = tiny;
            }
            d = 1.0 / d;
            double del = d * c;
            h *= del;
            if (Math.abs(del - 1.0) < eps) {
                return h;
            }
        }
        throw new ArithmeticException("incomplete beta continued fraction did not converge (x=" + x
                + ", a=" + a + ", b=" + b + ")");
    }
}
