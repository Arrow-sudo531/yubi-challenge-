package com.yubi.bond.engine;

import java.util.Locale;
import java.util.Objects;

/**
 * The market observation for one bond: a clean price, a dirty price (per 100 face) or a yield
 * (decimal, compounded at the coupon frequency).
 */
public record Quote(Type type, double value) {

    public enum Type { CLEAN, DIRTY, YIELD }

    public Quote {
        Objects.requireNonNull(type, "quote type");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("quote value must be finite");
        }
        if (type != Type.YIELD && value <= 0) {
            throw new IllegalArgumentException(type + " price must be positive; got " + value);
        }
    }

    public static Type parseType(String text) {
        try {
            String key = text.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
            return switch (key) {
                case "CLEAN_PRICE", "PRICE", "CLEAN" -> Type.CLEAN;
                case "DIRTY_PRICE", "FULL_PRICE", "INVOICE_PRICE", "DIRTY", "FULL" -> Type.DIRTY;
                case "YTM", "YIELD_TO_MATURITY", "YIELD" -> Type.YIELD;
                default -> Type.valueOf(key);
            };
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("quote_type must be CLEAN, DIRTY or YIELD; got '" + text + "'", e);
        }
    }
}
