package com.yubi.bond.schedule;

import java.util.Locale;
import java.util.Objects;

/** Coupon frequency. */
public enum Frequency {
    ANNUAL(1), SEMI_ANNUAL(2), QUARTERLY(4), MONTHLY(12);

    private final int perYear;

    Frequency(int perYear) {
        this.perYear = perYear;
    }

    /** Coupons per year. */
    public int perYear() {
        return perYear;
    }

    /** Months in one regular coupon period. */
    public int months() {
        return 12 / perYear;
    }

    /** Accepts names ({@code "SEMI_ANNUAL"}, {@code "semi-annual"}) or coupons per year ({@code "2"}). */
    public static Frequency parse(String text) {
        Objects.requireNonNull(text, "frequency");
        String key = text.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        for (Frequency f : values()) {
            if (f.name().equals(key) || String.valueOf(f.perYear).equals(key)) {
                return f;
            }
        }
        switch (key) {
            case "SEMIANNUAL", "SEMI_ANNUALLY", "SEMIANNUALLY", "HALF_YEARLY", "HALFYEARLY", "S", "SA", "6M" -> {
                return SEMI_ANNUAL;
            }
            case "ANNUALLY", "YEARLY", "A", "1Y", "12M" -> {
                return ANNUAL;
            }
            case "Q", "3M" -> {
                return QUARTERLY;
            }
            case "M", "1M" -> {
                return MONTHLY;
            }
            default -> {
                // fall through to the error below
            }
        }
        throw new IllegalArgumentException("Unknown frequency: '" + text
                + "'. Supported: ANNUAL, SEMI_ANNUAL, QUARTERLY, MONTHLY (or 1, 2, 4, 12)");
    }
}
