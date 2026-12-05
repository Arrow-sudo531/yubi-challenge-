package com.yubi.bond.elasticity;

import java.util.List;
import java.util.Objects;

/**
 * Price elasticity of demand by ordinary least squares on logs:
 * <pre>
 *   ln Q_i = alpha + beta * ln P_i + e_i        beta = elasticity (dlnQ / dlnP)
 *   beta   = Sxy / Sxx,  alpha = ybar - beta xbar     (centred sums, two passes: numerically stable)
 *   s^2    = SSR / (n - 2)
 *   SE(beta) = sqrt(s^2 / Sxx)
 *   95% CI = beta +/- t(0.975, n - 2) * SE(beta)      (Student t quantile computed, not tabulated)
 * </pre>
 * Classical OLS assumptions: errors independent, homoscedastic, (approximately) normal for the t
 * interval. <b>Regression alone does not establish causation</b>: observed prices and quantities are
 * set jointly by supply and demand, so beta measures association unless price variation is exogenous
 * (e.g. an experiment or a valid instrument). This caveat is included in every result.
 *
 * <p>Rejected inputs: fewer than {@value #MIN_OBSERVATIONS} observations (no degrees of freedom for a
 * standard error), and constant price (the slope is not identified).
 */
public final class ElasticityEstimator {

    /** n - 2 >= 1 degree of freedom is needed for a standard error. */
    public static final int MIN_OBSERVATIONS = 3;

    /** ln-price range below this is treated as constant price (slope not identified). */
    public static final double MIN_LOG_PRICE_RANGE = 1e-9;

    public static final String CAUSATION_CAVEAT = "Observational log-log regression: the estimate is an "
            + "association between price and quantity, not a causal effect. Prices and quantities are "
            + "determined jointly by supply and demand; a causal elasticity needs exogenous price variation.";

    private ElasticityEstimator() {
    }

    /**
     * @param elasticity     beta
     * @param standardError  SE(beta)
     * @param ciLower        lower end of the 95% confidence interval
     * @param ciUpper        upper end of the 95% confidence interval
     * @param sampleSize     n
     * @param intercept      alpha
     * @param rSquared       coefficient of determination
     * @param tCritical      t(0.975, n - 2) used for the interval
     * @param caveat         {@link #CAUSATION_CAVEAT}
     */
    public record Result(double elasticity, double standardError, double ciLower, double ciUpper, int sampleSize,
                         double intercept, double rSquared, double tCritical, String caveat) {
    }

    public static Result estimate(List<DemandObservation> observations) {
        Objects.requireNonNull(observations, "observations");
        int n = observations.size();
        if (n < MIN_OBSERVATIONS) {
            throw new IllegalArgumentException("insufficient data: " + n + " observations; at least "
                    + MIN_OBSERVATIONS + " are needed for a standard error");
        }
        double[] x = new double[n];
        double[] y = new double[n];
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            DemandObservation o = Objects.requireNonNull(observations.get(i), "observation " + i);
            x[i] = StrictMath.log(o.price());
            y[i] = StrictMath.log(o.quantity());
            minX = Math.min(minX, x[i]);
            maxX = Math.max(maxX, x[i]);
        }
        if (maxX - minX < MIN_LOG_PRICE_RANGE) {
            throw new IllegalArgumentException("constant price: all " + n + " observations have (numerically) "
                    + "the same price, so the elasticity is not identified");
        }

        // Pass 1: means. Pass 2: centred sums.
        double sumX = 0.0;
        double sumY = 0.0;
        for (int i = 0; i < n; i++) {
            sumX += x[i];
            sumY += y[i];
        }
        double meanX = sumX / n;
        double meanY = sumY / n;
        double sxx = 0.0;
        double sxy = 0.0;
        double syy = 0.0;
        for (int i = 0; i < n; i++) {
            double dx = x[i] - meanX;
            double dy = y[i] - meanY;
            sxx += dx * dx;
            sxy += dx * dy;
            syy += dy * dy;
        }
        double beta = sxy / sxx;
        double alpha = meanY - beta * meanX;
        double ssr = 0.0;
        for (int i = 0; i < n; i++) {
            double r = y[i] - alpha - beta * x[i];
            ssr += r * r;
        }
        int dof = n - 2;
        double se = StrictMath.sqrt(ssr / dof / sxx);
        double t = StudentT.quantile(0.975, dof);
        double rSquared = syy == 0.0 ? 1.0 : 1.0 - ssr / syy;
        return new Result(beta, se, beta - t * se, beta + t * se, n, alpha, rSquared, t, CAUSATION_CAVEAT);
    }
}
