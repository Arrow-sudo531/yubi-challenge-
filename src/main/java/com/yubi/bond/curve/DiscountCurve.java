package com.yubi.bond.curve;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * An immutable discount curve with log-linear interpolation of discount factors.
 *
 * <h2>Conventions</h2>
 * <ul>
 *   <li>Time {@code t(d) = ACT/365F(referenceDate, d)}; {@code DF(referenceDate) = 1}.</li>
 *   <li>Between nodes, {@code ln DF} is linear in t, i.e. the instantaneous forward rate is constant on
 *       each segment ("piecewise-flat forwards"). DFs stay positive and are exact at every node.</li>
 *   <li><b>Extrapolation policy:</b> after the last node, the last segment's forward rate is held flat
 *       ({@code ln DF} continues on the same line). Dates before the reference date are rejected.
 *       Extrapolated values are flagged by {@link #isExtrapolated(LocalDate)} so output can report it.</li>
 *   <li>Zero rates are continuously compounded: {@code z(t) = -ln DF(t) / t}.</li>
 * </ul>
 * Lookup is a binary search over a primitive {@code double[]}: O(log n), no allocation.
 */
public final class DiscountCurve {

    private final LocalDate referenceDate;
    private final LocalDate[] nodeDates; // excludes the reference date
    private final double[] times;        // times[0] = 0 (reference date), then node times
    private final double[] logDf;        // logDf[0] = 0

    private DiscountCurve(LocalDate referenceDate, LocalDate[] nodeDates, double[] times, double[] logDf) {
        this.referenceDate = referenceDate;
        this.nodeDates = nodeDates;
        this.times = times;
        this.logDf = logDf;
    }

    /**
     * @param referenceDate valuation date, where DF = 1
     * @param dates         node dates, strictly increasing and after the reference date
     * @param discountFactors DFs at those dates, finite and positive
     */
    public static DiscountCurve of(LocalDate referenceDate, List<LocalDate> dates, List<Double> discountFactors) {
        Objects.requireNonNull(referenceDate, "referenceDate");
        if (dates.isEmpty() || dates.size() != discountFactors.size()) {
            throw new IllegalArgumentException("need one or more nodes with one discount factor each");
        }
        int n = dates.size();
        LocalDate[] nd = new LocalDate[n];
        double[] t = new double[n + 1];
        double[] l = new double[n + 1];
        LocalDate prev = referenceDate;
        for (int i = 0; i < n; i++) {
            LocalDate d = Objects.requireNonNull(dates.get(i), "node date");
            double df = Objects.requireNonNull(discountFactors.get(i), "discount factor");
            if (!d.isAfter(prev)) {
                throw new IllegalArgumentException("node dates must be strictly increasing and after the reference "
                        + "date " + referenceDate + "; got " + d + " after " + prev);
            }
            if (!Double.isFinite(df) || df <= 0.0) {
                throw new IllegalArgumentException("discount factor at " + d + " must be finite and positive; got " + df);
            }
            nd[i] = d;
            t[i + 1] = timeBetween(referenceDate, d);
            l[i + 1] = StrictMath.log(df);
            prev = d;
        }
        return new DiscountCurve(referenceDate, nd, t, l);
    }

    public LocalDate referenceDate() {
        return referenceDate;
    }

    public List<LocalDate> nodeDates() {
        return List.of(nodeDates);
    }

    public LocalDate lastNodeDate() {
        return nodeDates[nodeDates.length - 1];
    }

    /** ACT/365F time from the reference date. Rejects dates before it. */
    public double time(LocalDate date) {
        Objects.requireNonNull(date, "date");
        if (date.isBefore(referenceDate)) {
            throw new IllegalArgumentException("date " + date + " is before the curve reference date " + referenceDate);
        }
        return timeBetween(referenceDate, date);
    }

    public double discountFactor(LocalDate date) {
        return StrictMath.exp(logDiscountFactor(time(date)));
    }

    /** {@code ln DF(t)} for {@code t >= 0}. */
    public double logDiscountFactor(double t) {
        if (!(t >= 0.0) || !Double.isFinite(t)) {
            throw new IllegalArgumentException("time must be finite and >= 0; got " + t);
        }
        int last = times.length - 1;
        if (t >= times[last]) {
            // Flat-forward extrapolation: continue the last segment's line.
            double slope = (logDf[last] - logDf[last - 1]) / (times[last] - times[last - 1]);
            return logDf[last] + slope * (t - times[last]);
        }
        int i = Arrays.binarySearch(times, t);
        if (i >= 0) {
            return logDf[i];
        }
        int hi = -i - 1; // first index with times[hi] > t; hi >= 1 because times[0] = 0 <= t
        int lo = hi - 1;
        double w = (t - times[lo]) / (times[hi] - times[lo]);
        return logDf[lo] + w * (logDf[hi] - logDf[lo]);
    }

    /** Continuously compounded zero rate to {@code date} (date after the reference date). */
    public double zeroRate(LocalDate date) {
        double t = time(date);
        if (t == 0.0) {
            throw new IllegalArgumentException("zero rate undefined at the reference date");
        }
        return -logDiscountFactor(t) / t;
    }

    public boolean isExtrapolated(LocalDate date) {
        return date.isAfter(lastNodeDate());
    }

    static double timeBetween(LocalDate from, LocalDate to) {
        return ChronoUnit.DAYS.between(from, to) / 365.0;
    }

    @Override
    public String toString() {
        return "DiscountCurve[ref=" + referenceDate + ", nodes=" + nodeDates.length + ", last=" + lastNodeDate() + "]";
    }
}
