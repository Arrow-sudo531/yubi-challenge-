package com.yubi.bond.elasticity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ElasticityTest {

    static List<DemandObservation> obs(double[] p, double[] q) {
        List<DemandObservation> out = new ArrayList<>();
        for (int i = 0; i < p.length; i++) {
            out.add(new DemandObservation(p[i], q[i]));
        }
        return out;
    }

    @Test
    void tQuantileClosedForms() {
        // nu = 1 (Cauchy): t = tan(pi (p - 1/2)).
        assertEquals(Math.tan(Math.PI * 0.475), StudentT.quantile(0.975, 1), 1e-10);
        // nu = 2: t = a sqrt(2 / (1 - a^2)), a = 2p - 1.
        double a = 0.95;
        assertEquals(a * Math.sqrt(2 / (1 - a * a)), StudentT.quantile(0.975, 2), 1e-12);
        // Symmetry and the median.
        assertEquals(-StudentT.quantile(0.975, 7), StudentT.quantile(0.025, 7), 0.0);
        assertEquals(0.0, StudentT.quantile(0.5, 7));
        // Large nu approaches the normal quantile 1.959963984540054 from above.
        assertTrue(StudentT.quantile(0.975, 1e6) > 1.959963984540054);
        assertEquals(1.959963984540054, StudentT.quantile(0.975, 1e9), 1e-8);
    }

    /**
     * Exact 97.5% quantiles from mpmath 1.3.0 at 50 significant digits (tests/reference/
     * elasticity_reference.txt). SciPy 1.15.3's stats.t.ppf was rejected as the reference: it is off
     * by up to 4e-11 relative (df = 1, 2, 10, 100) against mpmath and the df = 1 closed form.
     */
    @org.junit.jupiter.params.ParameterizedTest(name = "t975 df={0}")
    @org.junit.jupiter.params.provider.CsvSource({
        // df, exact, documented relative tolerance
        "1, 12.706204736174704646, 5e-15", "2, 4.3026527297494638523, 5e-15", "3, 3.1824463052837095927, 5e-15",
        "5, 2.5705818356363155147, 5e-15", "10, 2.2281388519862747484, 5e-15", "30, 2.04227245630123831, 5e-15",
        "100, 1.9839715185235522866, 5e-15", "1000, 1.962339080826408485, 5e-15",
        "10000, 1.9602012398906262578, 1e-13", "100000, 1.9599877075346096386, 5e-12",
        "1000000, 1.9599663568141070353, 5e-12", "1000000000, 1.9599639869123254686, 5e-9",
    })
    void tQuantilesMatchExactValues(double df, double expected, double relTol) {
        assertEquals(expected, StudentT.quantile(0.975, df), relTol * expected);
    }

    /** mpmath 1.3.0, 50 digits: ln Gamma(a + 1/2) - ln Gamma(a). Checks the large-a series. */
    @org.junit.jupiter.params.ParameterizedTest(name = "a={0}")
    @org.junit.jupiter.params.provider.CsvSource({
        "100, 2.301335098202222779207902", "1000, 3.453752639496276857797822",
        "500000, 6.561181438702164397387025", "500000000, 10.01505932794323292337235",
    })
    void gammaHalfRatioMatchesExactValues(double a, double expected) {
        assertEquals(expected, StudentT.logGammaHalfRatio(a), 2e-15 * expected);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "cdf({0}; {1})")
    @org.junit.jupiter.params.provider.CsvSource({
        "1.0, 1, 0.750000000000000", "2.5, 4, 0.966616727594006", "-1.3, 7, 0.117383917696189",
        "0.2, 50, 0.578854095878208",
    })
    void tCdfMatchesSciPy(double t, int df, double expected) {
        assertEquals(expected, StudentT.cdf(t, df), 1e-13);
    }

    /** SYNTHETIC dataset; reference: SciPy stats.linregress on logs (elasticity_reference.py). */
    @Test
    void regressionMatchesSciPy() {
        double[] p = {98.2, 98.9, 99.4, 99.8, 100.1, 100.5, 100.9, 101.3, 101.8, 102.2, 102.9, 103.5};
        double[] q = {1520, 1410, 1385, 1302, 1290, 1215, 1188, 1120, 1075, 1050, 980, 940};
        ElasticityEstimator.Result r = ElasticityEstimator.estimate(obs(p, q));
        assertEquals(-9.360609457393153, r.elasticity(), 1e-11);
        assertEquals(0.212916551468316, r.standardError(), 1e-12);
        assertEquals(50.264822142957854, r.intercept(), 1e-10);
        assertEquals(0.994852819125976, r.rSquared(), 1e-12);
        assertEquals(-9.835017097946100, r.ciLower(), 1e-11);
        assertEquals(-8.886201816840206, r.ciUpper(), 1e-11);
        assertEquals(12, r.sampleSize());
    }

    @Test
    void logGammaKnownValues() {
        assertEquals(0.0, StudentT.logGamma(1.0), 1e-14);
        assertEquals(0.0, StudentT.logGamma(2.0), 1e-14);
        assertEquals(0.5 * Math.log(Math.PI), StudentT.logGamma(0.5), 1e-14); // Gamma(1/2) = sqrt(pi)
        assertEquals(Math.log(362880.0), StudentT.logGamma(10.0), 1e-12);     // 9!
    }

    @Test
    void exactPowerLawIsRecovered() {
        // Q = 1000 * P^-2.5 exactly: beta = -2.5, residuals ~ 0.
        double[] p = {90, 94, 97, 100, 103, 108, 111};
        double[] q = new double[p.length];
        for (int i = 0; i < p.length; i++) {
            q[i] = 1000 * Math.pow(p[i], -2.5);
        }
        ElasticityEstimator.Result r = ElasticityEstimator.estimate(obs(p, q));
        assertEquals(-2.5, r.elasticity(), 1e-12);
        assertEquals(Math.log(1000), r.intercept(), 1e-10);
        assertTrue(r.standardError() < 1e-12, "se " + r.standardError());
        assertEquals(1.0, r.rSquared(), 1e-12);
        assertEquals(7, r.sampleSize());
    }

    @Test
    void insufficientDataIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ElasticityEstimator.estimate(obs(new double[] {99, 101}, new double[] {10, 9})));
        assertTrue(e.getMessage().contains("insufficient data"));
        assertThrows(IllegalArgumentException.class, () -> ElasticityEstimator.estimate(List.of()));
    }

    @Test
    void constantPriceIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ElasticityEstimator.estimate(obs(new double[] {100, 100, 100, 100}, new double[] {5, 6, 7, 8})));
        assertTrue(e.getMessage().contains("constant price"));
        // Numerically constant: differences at the 1e-13 relative level.
        assertThrows(IllegalArgumentException.class, () -> ElasticityEstimator.estimate(
                obs(new double[] {100, 100 * (1 + 1e-13), 100 * (1 - 1e-13)}, new double[] {5, 6, 7})));
    }

    @Test
    void invalidObservationsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new DemandObservation(0.0, 10));
        assertThrows(IllegalArgumentException.class, () -> new DemandObservation(-1.0, 10));
        assertThrows(IllegalArgumentException.class, () -> new DemandObservation(100, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new DemandObservation(Double.NaN, 10));
        assertThrows(IllegalArgumentException.class, () -> new DemandObservation(100, Double.POSITIVE_INFINITY));
    }

    @Test
    void everyResultCarriesTheCausationCaveat() {
        ElasticityEstimator.Result r = ElasticityEstimator.estimate(
                obs(new double[] {95, 100, 105}, new double[] {12, 10, 9}));
        assertTrue(r.caveat().contains("not a causal effect"));
        assertEquals(1, r.sampleSize() - 2); // smallest valid sample: one degree of freedom
    }
}
