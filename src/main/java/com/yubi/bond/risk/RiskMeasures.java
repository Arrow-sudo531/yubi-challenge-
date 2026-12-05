package com.yubi.bond.risk;

import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.SettledBond;

/**
 * Yield-based risk measures at yield y, all from the dirty price (per 100 face).
 * With {@code v = 1/(1+y/f)} and {@code t_i} in coupon periods:
 * <pre>
 *   Macaulay duration (years)  D_mac = sum (t_i/f) CF_i v^t_i / P
 *   Modified duration (years)  D_mod = -P'/P = D_mac / (1 + y/f)
 *   Convexity (years^2)        C     =  P''/P = sum t_i(t_i+1) CF_i v^(t_i+2) / (f^2 P)
 *   DV01 (price per 100 face)  DV01  = -P' * 0.0001   (price fall for a +1bp yield move; positive)
 * </pre>
 *
 * @param yield             yield the measures are evaluated at
 * @param dirtyPrice        P(y)
 * @param macaulayDuration  years
 * @param modifiedDuration  years
 * @param convexity         years squared
 * @param dv01              per 100 face, for 1 basis point
 */
public record RiskMeasures(double yield, double dirtyPrice, double macaulayDuration, double modifiedDuration,
                           double convexity, double dv01) {

    public static final double ONE_BP = 1e-4;

    public static RiskMeasures at(SettledBond sb, double y) {
        BondPricer.PriceDerivatives pd = BondPricer.priceDerivatives(sb, y);
        double p = pd.dirty();
        int f = sb.frequency();
        return new RiskMeasures(y, p,
                pd.timeWeighted() / (f * p),
                -pd.firstDeriv() / p,
                pd.secondDeriv() / p,
                -pd.firstDeriv() * ONE_BP);
    }
}
