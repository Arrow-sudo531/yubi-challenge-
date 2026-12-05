package com.yubi.bond.daycount;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Day-count conventions. Each returns the accrual year fraction between {@code start} (inclusive)
 * and {@code end} (exclusive).
 *
 * <p>Sources for the definitions:
 * <ul>
 *   <li>30/360 Bond Basis, Act/360, Act/365F: 2006 ISDA Definitions, Section 4.16 (f), (e), (d).</li>
 *   <li>Act/Act ICMA: ICMA Rule 251; ISDA memo "EMU and Market Conventions: Recent Developments"
 *       (1998), which also gives the worked stub examples used in the tests.</li>
 * </ul>
 *
 * <p>All numerators and denominators are exact integers; the only floating-point operation is the
 * final division (plus a sum over notional periods for ICMA stubs), so results are deterministic.
 */
public enum DayCount {

    /** 30/360 Bond Basis (ISDA 4.16(f)). D1=31 -> 30; D2=31 -> 30 only if D1 is now 30. No February rule. */
    THIRTY_360_BOND_BASIS("30/360") {
        @Override
        public double yearFraction(LocalDate start, LocalDate end, IcmaReference ref) {
            return dayCount(start, end) / 360.0;
        }

        @Override
        public long dayCount(LocalDate start, LocalDate end) {
            checkOrder(start, end);
            int d1 = start.getDayOfMonth();
            int d2 = end.getDayOfMonth();
            if (d1 == 31) {
                d1 = 30;
            }
            if (d2 == 31 && d1 == 30) {
                d2 = 30;
            }
            return 360L * (end.getYear() - start.getYear())
                    + 30L * (end.getMonthValue() - start.getMonthValue())
                    + (d2 - d1);
        }
    },

    /** Actual/360 (ISDA 4.16(e)). */
    ACT_360("ACT/360") {
        @Override
        public double yearFraction(LocalDate start, LocalDate end, IcmaReference ref) {
            return dayCount(start, end) / 360.0;
        }
    },

    /** Actual/365 Fixed (ISDA 4.16(d)). The denominator is 365 in leap years too. */
    ACT_365F("ACT/365F") {
        @Override
        public double yearFraction(LocalDate start, LocalDate end, IcmaReference ref) {
            return dayCount(start, end) / 365.0;
        }
    },

    /**
     * Actual/Actual ICMA. The year fraction of a period is
     * {@code sum over notional coupon periods P overlapping [start, end) of
     * overlapDays(P) / (frequency * days(P))}.
     *
     * <p>Notional periods come from the bond's coupon schedule rolled from a regular coupon date
     * (the anchor) in steps of 12/frequency months. A regular period gives exactly 1/frequency; a
     * short stub is a fraction of one notional period; a long stub spans two or more notional
     * periods. This is one formula for regular, short and long periods, not three special cases.
     */
    ACT_ACT_ICMA("ACT/ACT ICMA") {
        @Override
        public double yearFraction(LocalDate start, LocalDate end, IcmaReference ref) {
            checkOrder(start, end);
            if (ref == null) {
                throw new IllegalArgumentException("ACT/ACT ICMA needs the coupon reference period (IcmaReference)");
            }
            if (start.equals(end)) {
                return 0.0;
            }
            // Find k such that notional(k) <= start < notional(k+1).
            int k = ref.indexAtOrBefore(start);
            double fraction = 0.0;
            LocalDate periodStart = ref.notionalDate(k);
            while (periodStart.isBefore(end)) {
                LocalDate periodEnd = ref.notionalDate(k + 1);
                LocalDate overlapStart = start.isAfter(periodStart) ? start : periodStart;
                LocalDate overlapEnd = end.isBefore(periodEnd) ? end : periodEnd;
                long overlap = ChronoUnit.DAYS.between(overlapStart, overlapEnd);
                long periodDays = ChronoUnit.DAYS.between(periodStart, periodEnd);
                fraction += (double) overlap / ((double) ref.frequency() * periodDays);
                k++;
                periodStart = periodEnd;
            }
            return fraction;
        }
    };

    private final String label;

    DayCount(String label) {
        this.label = label;
    }

    /** Human-readable name used in input and output files. */
    public String label() {
        return label;
    }

    /**
     * Year fraction for an accrual period. {@code ref} is required for ACT/ACT ICMA and ignored by
     * the other conventions.
     */
    public abstract double yearFraction(LocalDate start, LocalDate end, IcmaReference ref);

    /** Year fraction for conventions that need no coupon reference period. */
    public double yearFraction(LocalDate start, LocalDate end) {
        return yearFraction(start, end, null);
    }

    /**
     * The convention's day count (numerator) between the dates. Actual days unless overridden.
     * Exposed so that output can show the auditable integer behind each year fraction.
     */
    public long dayCount(LocalDate start, LocalDate end) {
        checkOrder(start, end);
        return ChronoUnit.DAYS.between(start, end);
    }

    /** Parses a label such as {@code "30/360"} or {@code "ACT/ACT ICMA"}, case-insensitively. */
    public static DayCount fromLabel(String text) {
        Objects.requireNonNull(text, "day count");
        String normalized = text.trim().toUpperCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
        for (DayCount dc : values()) {
            if (dc.label.equals(normalized) || dc.name().equals(normalized)) {
                return dc;
            }
        }
        throw new IllegalArgumentException("Unknown day count: '" + text
                + "'. Supported: 30/360, ACT/360, ACT/365F, ACT/ACT ICMA");
    }

    static void checkOrder(LocalDate start, LocalDate end) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("end " + end + " is before start " + start);
        }
    }
}
