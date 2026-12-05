package com.yubi.bond.calendar;

import java.util.Locale;
import java.util.Objects;

/** How a date that falls on a non-business day is moved (2006 ISDA Definitions, Section 4.12). */
public enum BusinessDayConvention {
    /** Keep the date as is. */
    UNADJUSTED,
    /** Next business day. */
    FOLLOWING,
    /** Next business day, unless that is in the next calendar month; then the previous business day. */
    MODIFIED_FOLLOWING,
    /** Previous business day. */
    PRECEDING;

    /** Accepts e.g. {@code "Modified Following"}, {@code "modified_following"}, {@code "MF"}. */
    public static BusinessDayConvention parse(String text) {
        Objects.requireNonNull(text, "business day convention");
        String key = text.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        return switch (key) {
            case "UNADJUSTED", "NONE" -> UNADJUSTED;
            case "FOLLOWING", "F" -> FOLLOWING;
            case "MODIFIED_FOLLOWING", "MODIFIEDFOLLOWING", "MF" -> MODIFIED_FOLLOWING;
            case "PRECEDING", "P" -> PRECEDING;
            default -> throw new IllegalArgumentException("Unknown business day convention: '" + text
                    + "'. Supported: UNADJUSTED, FOLLOWING, MODIFIED_FOLLOWING, PRECEDING");
        };
    }
}
