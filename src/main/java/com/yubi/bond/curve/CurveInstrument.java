package com.yubi.bond.curve;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.schedule.Frequency;
import java.time.LocalDate;
import java.util.Objects;

/** Market instruments the curve is bootstrapped from. All start on the curve reference date. */
public sealed interface CurveInstrument permits CurveInstrument.Deposit, CurveInstrument.ParBond {

    String id();

    LocalDate maturity();

    /**
     * Money-market deposit from the reference date to {@code maturity}, simple interest:
     * {@code DF(maturity) = 1 / (1 + rate * dayCount(reference, maturity))}.
     */
    record Deposit(String id, LocalDate maturity, double rate, DayCount dayCount) implements CurveInstrument {
        public Deposit {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(maturity, "maturity");
            Objects.requireNonNull(dayCount, "dayCount");
            if (!Double.isFinite(rate)) {
                throw new IllegalArgumentException("deposit " + id + ": rate must be finite");
            }
            if (dayCount == DayCount.ACT_ACT_ICMA) {
                throw new IllegalArgumentException("deposit " + id + ": ACT/ACT ICMA needs a coupon schedule; "
                        + "use ACT/360 or ACT/365F");
            }
        }
    }

    /**
     * A fixed-coupon bullet bond issued on the reference date and priced at par (dirty = clean = 100):
     * {@code sum_i 100 * c * yf_i * DF(pay_i) + 100 * DF(pay_n) = 100}.
     */
    record ParBond(String id, LocalDate maturity, double couponRate, Frequency frequency, DayCount dayCount,
                   BusinessDayConvention paymentConvention) implements CurveInstrument {
        public ParBond {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(maturity, "maturity");
            Objects.requireNonNull(frequency, "frequency");
            Objects.requireNonNull(dayCount, "dayCount");
            Objects.requireNonNull(paymentConvention, "paymentConvention");
            if (!Double.isFinite(couponRate) || couponRate < 0.0 || couponRate > 1.0) {
                throw new IllegalArgumentException("par bond " + id + ": couponRate must be a decimal in [0, 1]");
            }
        }
    }
}
