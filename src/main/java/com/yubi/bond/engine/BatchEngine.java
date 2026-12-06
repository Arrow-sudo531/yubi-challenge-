package com.yubi.bond.engine;

import com.yubi.bond.curve.CurvePricer;
import com.yubi.bond.curve.DiscountCurve;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.instrument.DatedAmount;
import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.CashFlow;
import com.yubi.bond.pricing.SettledBond;
import com.yubi.bond.risk.RiskMeasures;
import com.yubi.bond.risk.SolverException;
import com.yubi.bond.risk.YieldSolver;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.IntStream;

/**
 * Prices a batch of records.
 *
 * <h2>Determinism and concurrency</h2>
 * <ul>
 *   <li>{@link #priceOne} is a pure function of an immutable record and an immutable curve: no shared
 *       mutable state, no caches, no clocks, no randomness. Each record is computed by exactly the same
 *       sequence of floating-point operations whichever thread runs it.</li>
 *   <li>Parallel runs use a dedicated {@link ForkJoinPool} of the requested size and an ordered
 *       parallel stream; {@code toList()} on an ordered stream keeps encounter order, so results come
 *       back in input order. Hence sequential and parallel runs give byte-identical output (tested).</li>
 *   <li>One record failing never affects another: every exception is caught per record and turned
 *       into a {@link BondResult.Failed} with an error code.</li>
 * </ul>
 */
public final class BatchEngine {

    private BatchEngine() {
    }

    /**
     * @param curve   discount curve, or null if unavailable
     * @param curveUnavailableReason why the curve is missing (used when {@code curve} is null)
     * @param threads 1 = sequential on the calling thread; more = dedicated pool of that size
     */
    public static List<BondResult> priceAll(List<BondRecord> records, DiscountCurve curve,
                                            String curveUnavailableReason, int threads) {
        if (threads < 1) {
            throw new IllegalArgumentException("threads must be >= 1");
        }
        if (threads == 1) {
            List<BondResult> out = new ArrayList<>(records.size());
            for (BondRecord r : records) {
                out.add(priceOne(r, curve, curveUnavailableReason));
            }
            return out;
        }
        ForkJoinPool pool = new ForkJoinPool(threads);
        try {
            return pool.submit(() -> IntStream.range(0, records.size()).parallel()
                    .mapToObj(i -> priceOne(records.get(i), curve, curveUnavailableReason))
                    .toList()).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("batch pricing interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("batch pricing failed", e.getCause());
        } finally {
            pool.shutdown();
        }
    }

    /** Prices one record. Never throws for bad input: failures become {@link BondResult.Failed}. */
    public static BondResult priceOne(BondRecord record, DiscountCurve curve, String curveUnavailableReason) {
        if (record instanceof BondRecord.Invalid inv) {
            return new BondResult.Failed(inv.index(), inv.id(), inv.line(), inv.code(), inv.message());
        }
        BondRecord.Valid r = (BondRecord.Valid) record;
        try {
            SettledBond sb = BondPricer.settle(r.bond(), r.settlement());
            double y;
            int iterations = 0;
            switch (r.quote().type()) {
                case YIELD -> {
                    y = r.quote().value();
                    BondPricer.dirtyPrice(sb, y); // validates 1 + y/f > 0
                }
                case CLEAN -> {
                    YieldSolver.Result s = YieldSolver.solveFromClean(sb, r.quote().value());
                    y = s.yield();
                    iterations = s.iterations();
                }
                case DIRTY -> {
                    YieldSolver.Result s = YieldSolver.solveFromDirty(sb, r.quote().value());
                    y = s.yield();
                    iterations = s.iterations();
                }
                default -> throw new IllegalStateException("unknown quote type");
            }
            double dirty = BondPricer.dirtyPrice(sb, y);
            double accrued = sb.accruedInterest();
            RiskMeasures risk = RiskMeasures.at(sb, y);
            BondResult.CurveMeasures cm = curveMeasures(sb, curve, curveUnavailableReason, dirty);
            return new BondResult.Priced(r.index(), r.id(), r.line(), r.settlement(), r.quote(), y, iterations,
                    accrued, dirty - accrued, dirty, risk, cm, sb.cashFlows(), workouts(sb, y, dirty));
        } catch (SolverException e) {
            return new BondResult.Failed(r.index(), r.id(), r.line(), ErrorCode.SOLVER_ERROR, e.getMessage());
        } catch (IllegalArgumentException e) {
            return new BondResult.Failed(r.index(), r.id(), r.line(), ErrorCode.PRICING_ERROR, e.getMessage());
        } catch (RuntimeException e) {
            return new BondResult.Failed(r.index(), r.id(), r.line(), ErrorCode.INTERNAL_ERROR,
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Yield to each call/put date from the bond's dirty price, and the price to each date at its yield. */
    static BondResult.Workouts workouts(SettledBond sb, double ytm, double dirty) {
        Bond bond = sb.bond();
        if (bond.calls().isEmpty() && bond.puts().isEmpty()) {
            return null;
        }
        List<BondResult.Workout> items = new ArrayList<>();
        int expired = 0;
        double clean = dirty - sb.accruedInterest();
        double ytw = ytm;
        double ptw = clean;
        String worst = "MATURITY";
        for (int k = 0; k < 2; k++) {
            String type = k == 0 ? "CALL" : "PUT";
            for (DatedAmount ex : k == 0 ? bond.calls() : bond.puts()) {
                if (!ex.date().isAfter(sb.settlement())) {
                    expired++;
                    continue;
                }
                SettledBond w = BondPricer.toExercise(sb, ex);
                double priceAtYtm = BondPricer.dirtyPrice(w, ytm) - sb.accruedInterest();
                double y;
                String error = null;
                try {
                    y = YieldSolver.solveFromDirty(w, dirty).yield();
                } catch (SolverException | IllegalArgumentException e) {
                    y = Double.NaN;
                    error = e.getMessage();
                }
                items.add(new BondResult.Workout(type, ex.date(), ex.amount(), y, priceAtYtm, error));
                if (k == 0) {
                    if (error == null && y < ytw) {
                        ytw = y;
                        worst = "CALL " + ex.date();
                    }
                    ptw = Math.min(ptw, priceAtYtm);
                }
            }
        }
        return new BondResult.Workouts(items, expired, ytw, ptw, worst);
    }

    private static BondResult.CurveMeasures curveMeasures(SettledBond sb, DiscountCurve curve, String reason,
                                                          double dirty) {
        if (curve == null) {
            return new BondResult.CurveMeasures.Unavailable(reason == null ? "no curve supplied" : reason);
        }
        try {
            double curveDirty = CurvePricer.dirtyPrice(sb, curve);
            double z = CurvePricer.zSpread(sb, curve, dirty).spread();
            boolean extrapolated = false;
            for (CashFlow cf : sb.cashFlows()) {
                extrapolated |= curve.isExtrapolated(cf.paymentDate());
            }
            return new BondResult.CurveMeasures.Available(curveDirty, z, extrapolated);
        } catch (IllegalArgumentException | SolverException e) {
            return new BondResult.CurveMeasures.Unavailable(e.getMessage());
        }
    }
}
