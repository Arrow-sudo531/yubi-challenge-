package com.yubi.bond.elasticity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import org.junit.jupiter.api.Test;

/** Statistical and invariance properties on SYNTHETIC data generated from a known elasticity. */
class ElasticityPropertiesTest {

    static final String SEED = "20261206";

    /** SYNTHETIC: ln Q = alpha + beta ln P + N(0, sigma^2), ln P uniform on [ln 90, ln 110]. */
    static List<DemandObservation> synthetic(Random rnd, int n, double alpha, double beta, double sigma) {
        List<DemandObservation> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double lnP = Math.log(90) + rnd.nextDouble() * (Math.log(110) - Math.log(90));
            double lnQ = alpha + beta * lnP + sigma * rnd.nextGaussian();
            out.add(new DemandObservation(Math.exp(lnP), Math.exp(lnQ)));
        }
        return out;
    }

    /**
     * The 95% interval covers the true elasticity in about 95% of repeated samples. 4000 datasets
     * (n = 25) from one fixed java.util.Random seed; binomial s.d. of the coverage is 0.0034, so the
     * acceptance band [0.935, 0.965] is about +/- 4.4 s.d. Deterministic, so it cannot flake.
     */
    @Test
    void confidenceIntervalCoverageIsNominal() {
        Random rnd = new Random(20261206L);
        int trials = 4000;
        int covered = 0;
        for (int k = 0; k < trials; k++) {
            double beta = -5.0 * rnd.nextDouble();
            double sigma = 0.01 + 0.2 * rnd.nextDouble();
            ElasticityEstimator.Result r = ElasticityEstimator.estimate(synthetic(rnd, 25, 30.0, beta, sigma));
            if (r.ciLower() <= beta && beta <= r.ciUpper()) {
                covered++;
            }
        }
        double coverage = covered / (double) trials;
        System.out.println("Elasticity 95% CI empirical coverage: " + coverage + " over " + trials + " synthetic datasets");
        assertTrue(coverage >= 0.935 && coverage <= 0.965, "coverage " + coverage);
    }

    /** Rescaling price or quantity units changes only the intercept, not the elasticity. */
    @Property(tries = 300, seed = SEED)
    void unitsDoNotChangeElasticity(@ForAll @LongRange(min = 1, max = Long.MAX_VALUE) long dataSeed,
                                    @ForAll @IntRange(min = 3, max = 200) int n) {
        List<DemandObservation> data = synthetic(new Random(dataSeed), n, 20.0, -2.0, 0.1);
        ElasticityEstimator.Result base = ElasticityEstimator.estimate(data);
        List<DemandObservation> scaled = data.stream()
                .map(o -> new DemandObservation(o.price() * 7.3, o.quantity() * 0.01)).toList();
        ElasticityEstimator.Result r = ElasticityEstimator.estimate(scaled);
        assertEquals(base.elasticity(), r.elasticity(), 1e-9 * Math.max(1, Math.abs(base.elasticity())));
        assertEquals(base.standardError(), r.standardError(), 1e-9 * Math.max(1e-6, base.standardError()) + 1e-12);
    }

    /** Order of observations does not matter (beyond floating-point rounding). */
    @Property(tries = 300, seed = SEED)
    void orderDoesNotMatter(@ForAll @LongRange(min = 1, max = Long.MAX_VALUE) long dataSeed,
                            @ForAll @IntRange(min = 3, max = 200) int n) {
        List<DemandObservation> data = synthetic(new Random(dataSeed), n, 20.0, -1.5, 0.2);
        List<DemandObservation> shuffled = new ArrayList<>(data);
        Collections.shuffle(shuffled, new Random(dataSeed ^ 0x5DEECE66DL));
        ElasticityEstimator.Result a = ElasticityEstimator.estimate(data);
        ElasticityEstimator.Result b = ElasticityEstimator.estimate(shuffled);
        assertEquals(a.elasticity(), b.elasticity(), 1e-10 * Math.max(1, Math.abs(a.elasticity())));
        assertEquals(a.sampleSize(), b.sampleSize());
    }
}
