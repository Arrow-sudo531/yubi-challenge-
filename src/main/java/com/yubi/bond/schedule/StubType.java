package com.yubi.bond.schedule;

import java.util.Locale;
import java.util.Objects;

/**
 * Where an irregular period goes when issue-to-maturity is not a whole number of coupon periods.
 *
 * <p>Front stubs roll the regular dates backward from maturity; back stubs roll forward from the
 * issue date. "Long" merges the leftover piece into the adjacent regular period.
 */
public enum StubType {
    /** The term must be a whole number of periods; otherwise schedule generation fails. */
    NONE,
    SHORT_FRONT,
    LONG_FRONT,
    SHORT_BACK,
    LONG_BACK;

    /** Front stubs are generated backward from maturity. */
    public boolean rollsBackward() {
        return this == NONE || this == SHORT_FRONT || this == LONG_FRONT;
    }

    public static StubType parse(String text) {
        Objects.requireNonNull(text, "stub type");
        String key = text.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        try {
            return valueOf(key);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown stub type: '" + text
                    + "'. Supported: NONE, SHORT_FRONT, LONG_FRONT, SHORT_BACK, LONG_BACK", e);
        }
    }
}
