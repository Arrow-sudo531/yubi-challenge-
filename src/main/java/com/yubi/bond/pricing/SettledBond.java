package com.yubi.bond.pricing;

import com.yubi.bond.instrument.Bond;
import java.time.LocalDate;
import java.util.List;

/**
 * A bond prepared for one settlement date: everything that does not depend on yield is computed
 * once, so the yield solver and risk measures only evaluate {@code sum(amount_i * v^periods_i)}.
 *
 * <p>The primitive arrays are private copies and never exposed, so instances are immutable and safe
 * to share across threads.
 */
public final class SettledBond {

    private final Bond bond;
    private final LocalDate settlement;
    private final double accruedInterest;
    private final List<CashFlow> cashFlows;
    private final double[] amounts;
    private final double[] periods;
    private final int frequency;

    SettledBond(Bond bond, LocalDate settlement, double accruedInterest, List<CashFlow> cashFlows) {
        this.bond = bond;
        this.settlement = settlement;
        this.accruedInterest = accruedInterest;
        this.cashFlows = List.copyOf(cashFlows);
        this.amounts = this.cashFlows.stream().mapToDouble(CashFlow::amount).toArray();
        this.periods = this.cashFlows.stream().mapToDouble(CashFlow::periods).toArray();
        this.frequency = bond.schedule().frequency().perYear();
    }

    public Bond bond() {
        return bond;
    }

    public LocalDate settlement() {
        return settlement;
    }

    /** Accrued interest per 100 face at settlement. */
    public double accruedInterest() {
        return accruedInterest;
    }

    /** Future cash flows (accrual end after settlement), in date order. */
    public List<CashFlow> cashFlows() {
        return cashFlows;
    }

    /** Yield compounding frequency (= coupon frequency). */
    public int frequency() {
        return frequency;
    }

    /** Compact description for diagnostics and test failure reports. */
    @Override
    public String toString() {
        return "SettledBond[" + bond.id() + ", coupon=" + bond.couponRate() + ", " + bond.dayCount().label()
                + ", " + bond.scheduleRule() + ", settlement=" + settlement + ", flows=" + amounts.length + "]";
    }

    int size() {
        return amounts.length;
    }

    double amount(int i) {
        return amounts[i];
    }

    double periods(int i) {
        return periods[i];
    }
}
