package com.yubi.bond.pricing;

import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.daycount.IcmaReference;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.schedule.CouponPeriod;
import com.yubi.bond.schedule.Schedule;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Yield-based bond pricing. All prices are per 100 face.
 *
 * <h2>Conventions (stated explicitly)</h2>
 * <ul>
 *   <li><b>Coupon</b> of period i: {@code 100 * couponRate * dayCount.yearFraction(start_i, end_i)}.
 *       Accrual dates are unadjusted unless the term sheet asks otherwise.</li>
 *   <li><b>Accrued interest</b>: {@code 100 * couponRate * dayCount.yearFraction(start_k, settlement)}
 *       for the period k with {@code start_k <= settlement < end_k}. Zero on a coupon date.
 *       No ex-coupon period.</li>
 *   <li><b>Dirty price</b> (ICMA / street convention, yield compounded at the coupon frequency f):
 *       {@code P = sum_i CF_i * (1 + y/f)^(-t_i)}, where {@code t_i = f * ActAct_ICMA(settlement, end_i)}
 *       is the time in coupon periods to the (unadjusted) accrual end of flow i, measured on the
 *       bond's regular coupon grid. Business-day shifts of payment dates are not discounted
 *       (standard street-yield convention).</li>
 *   <li><b>Clean price</b> = dirty price - accrued interest.</li>
 *   <li>Flows belong to the buyer iff {@code accrualEnd > settlement}. Settlement must satisfy
 *       {@code issue <= settlement < maturity}.</li>
 *   <li>Yields must satisfy {@code 1 + y/f > 0}; negative yields above that bound are allowed.</li>
 * </ul>
 *
 * <p>With this convention a regular bond on a coupon date with yield equal to coupon prices at
 * exactly 100 (geometric series), which the invariant tests check.
 */
public final class BondPricer {

    private BondPricer() {
    }

    /** All cash flows of the bond over its life, before any settlement filtering (periods = NaN). */
    public static List<CashFlow> allCashFlows(Bond bond) {
        Schedule s = bond.schedule();
        List<CashFlow> out = new ArrayList<>(s.periods().size() + 1);
        for (CouponPeriod p : s.periods()) {
            if (!bond.isZeroCoupon()) {
                double yf = couponFraction(bond, p.accrualStart(), p.accrualEnd());
                out.add(new CashFlow(CashFlow.Type.COUPON, p.accrualStart(), p.accrualEnd(), p.paymentDate(),
                        yf, 100.0 * bond.couponRate() * yf, Double.NaN));
            }
        }
        CouponPeriod last = s.periods().get(s.periods().size() - 1);
        out.add(new CashFlow(CashFlow.Type.REDEMPTION, last.accrualEnd(), last.accrualEnd(), last.paymentDate(),
                0.0, bond.redemption(), Double.NaN));
        return out;
    }

    /** Prepares the bond for a settlement date: accrued interest and the remaining flows with times. */
    public static SettledBond settle(Bond bond, LocalDate settlement) {
        Objects.requireNonNull(bond, "bond");
        Objects.requireNonNull(settlement, "settlement");
        Schedule s = bond.schedule();
        if (settlement.isBefore(s.startDate())) {
            throw new IllegalArgumentException("settlement " + settlement + " is before issue " + s.startDate());
        }
        if (!settlement.isBefore(s.endDate())) {
            throw new IllegalArgumentException("settlement " + settlement + " is at or after maturity "
                    + s.endDate() + "; no future cash flows to price");
        }
        int k = s.periodIndexContaining(settlement);
        CouponPeriod current = s.periods().get(k);
        double accrued = bond.isZeroCoupon() ? 0.0
                : 100.0 * bond.couponRate() * couponFraction(bond, current.accrualStart(), settlement);

        IcmaReference grid = s.icmaReference();
        int f = s.frequency().perYear();
        List<CashFlow> future = new ArrayList<>();
        for (CashFlow cf : allCashFlows(bond)) {
            if (cf.accrualEnd().isAfter(settlement)) {
                double t = f * DayCount.ACT_ACT_ICMA.yearFraction(settlement, cf.accrualEnd(), grid);
                future.add(new CashFlow(cf.type(), cf.accrualStart(), cf.accrualEnd(), cf.paymentDate(),
                        cf.accrualFraction(), cf.amount(), t));
            }
        }
        return new SettledBond(bond, settlement, accrued, future);
    }

    /** Dirty price per 100 face for yield {@code y} (decimal, compounded at the coupon frequency). */
    public static double dirtyPrice(SettledBond sb, double y) {
        double logGrowth = logOnePlusYieldOverF(y, sb.frequency());
        double sum = 0.0;
        for (int i = 0; i < sb.size(); i++) {
            sum += sb.amount(i) * StrictMath.exp(-sb.periods(i) * logGrowth);
        }
        return sum;
    }

    /**
     * Dirty price and its first two yield derivatives in one pass. With {@code v = 1/(1+y/f)}:
     * <pre>
     *   P   = sum CF_i v^t_i
     *   P'  = -sum t_i CF_i v^(t_i+1) / f
     *   P'' =  sum t_i (t_i+1) CF_i v^(t_i+2) / f^2
     * </pre>
     * Also returns {@code sum t_i CF_i v^t_i}, used for Macaulay duration.
     */
    public static PriceDerivatives priceDerivatives(SettledBond sb, double y) {
        int f = sb.frequency();
        double logGrowth = logOnePlusYieldOverF(y, f);
        double v = 1.0 / (1.0 + y / f);
        double p = 0.0;
        double tWeighted = 0.0;
        double ttWeighted = 0.0;
        for (int i = 0; i < sb.size(); i++) {
            double t = sb.periods(i);
            double pv = sb.amount(i) * StrictMath.exp(-t * logGrowth);
            p += pv;
            tWeighted += t * pv;
            ttWeighted += t * (t + 1.0) * pv;
        }
        double d1 = -tWeighted * v / f;
        double d2 = ttWeighted * v * v / ((double) f * f);
        return new PriceDerivatives(p, d1, d2, tWeighted);
    }

    /**
     * @param dirty        dirty price P
     * @param firstDeriv   dP/dy
     * @param secondDeriv  d2P/dy2
     * @param timeWeighted sum t_i PV_i (t in coupon periods)
     */
    public record PriceDerivatives(double dirty, double firstDeriv, double secondDeriv, double timeWeighted) {
    }

    /** Clean price per 100 face for yield {@code y}. */
    public static double cleanPrice(SettledBond sb, double y) {
        return dirtyPrice(sb, y) - sb.accruedInterest();
    }

    /** {@code ln(1 + y/f)}, validating {@code 1 + y/f > 0}. Uses log1p for accuracy near y = 0. */
    static double logOnePlusYieldOverF(double y, int f) {
        if (!Double.isFinite(y)) {
            throw new IllegalArgumentException("yield must be finite; got " + y);
        }
        double x = y / f;
        if (!(1.0 + x > 0.0)) {
            throw new IllegalArgumentException("1 + y/f must be positive; got y=" + y + ", f=" + f);
        }
        return StrictMath.log1p(x);
    }

    private static double couponFraction(Bond bond, LocalDate start, LocalDate end) {
        return bond.dayCount().yearFraction(start, end, bond.schedule().icmaReference());
    }
}
