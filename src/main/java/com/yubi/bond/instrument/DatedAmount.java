package com.yubi.bond.instrument;

import java.time.LocalDate;
import java.util.Objects;

/**
 * A date with an amount per 100 face: a principal repayment (amortization) or an exercise price
 * (call or put).
 */
public record DatedAmount(LocalDate date, double amount) {
    public DatedAmount {
        Objects.requireNonNull(date, "date");
    }
}
