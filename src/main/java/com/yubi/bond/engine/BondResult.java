package com.yubi.bond.engine;

import com.yubi.bond.pricing.CashFlow;
import com.yubi.bond.risk.RiskMeasures;
import java.time.LocalDate;
import java.util.List;

/** Pricing outcome for one input record. Immutable; output order is {@link #index()}. */
public sealed interface BondResult permits BondResult.Priced, BondResult.Failed {

    int index();

    String id();

    /**
     * @param quote          the input quote
     * @param yield          yield (decimal, compounded at coupon frequency): solved, or the quote
     * @param solverIterations iterations used to solve the yield (0 if the quote was a yield)
     * @param accrued        accrued interest per 100
     * @param clean          clean price per 100
     * @param dirty          dirty price per 100
     * @param risk           durations, convexity, DV01 at {@code yield}
     * @param curve          curve-based measures, or the reason they are unavailable
     * @param cashFlows      remaining cash flows with discounting times (audit trail)
     */
    record Priced(int index, String id, int line, LocalDate settlement, Quote quote, double yield,
                  int solverIterations, double accrued, double clean, double dirty, RiskMeasures risk,
                  CurveMeasures curve, List<CashFlow> cashFlows) implements BondResult {
        public Priced {
            cashFlows = List.copyOf(cashFlows);
        }
    }

    record Failed(int index, String id, int line, ErrorCode code, String message) implements BondResult {
    }

    /** Curve-based price and Z-spread, or why they could not be computed (never silently omitted). */
    sealed interface CurveMeasures permits CurveMeasures.Available, CurveMeasures.Unavailable {

        /**
         * @param curveDirty       dirty price discounting at the curve (zero spread)
         * @param zSpread          continuous spread over the curve's zero rates matching {@code dirty}
         * @param usesExtrapolation true if any cash flow is paid after the curve's last node
         */
        record Available(double curveDirty, double zSpread, boolean usesExtrapolation) implements CurveMeasures {
        }

        record Unavailable(String reason) implements CurveMeasures {
        }
    }
}
