package com.yubi.bond.io;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Typed, strict access to a record's text fields. Every problem raises {@link IllegalArgumentException}
 * naming the field, so a bad record gets a precise per-record error.
 *
 * <p>Numbers must be plain decimals ({@code -12.5}, {@code 0.0425}, {@code 1e-3}); NaN, Infinity, hex
 * and thousands separators are rejected. Dates: see {@link #parseDate}. Empty means absent.
 */
public final class Fields {

    private static final Pattern DECIMAL = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?");

    private final Map<String, String> values;

    public Fields(Map<String, String> values) {
        this.values = values;
    }

    public boolean has(String name) {
        String v = values.get(name);
        return v != null && !v.isBlank();
    }

    public String text(String name) {
        if (!has(name)) {
            throw new IllegalArgumentException("missing required field '" + name + "'");
        }
        return values.get(name).trim();
    }

    public String text(String name, String dflt) {
        return has(name) ? values.get(name).trim() : dflt;
    }

    public double number(String name) {
        return parseNumber(name, text(name));
    }

    public double number(String name, double dflt) {
        return has(name) ? number(name) : dflt;
    }

    public LocalDate date(String name) {
        return parseDate(name, text(name));
    }

    /**
     * A rate as a decimal: {@code 0.0725}, or with a percent sign {@code 7.25%} (divided by 100). A bare
     * number is never rescaled, so {@code 7.25} stays 7.25 and fails the coupon range check loudly.
     */
    public double rate(String name) {
        String v = text(name);
        if (v.endsWith("%")) {
            String digits = v.substring(0, v.length() - 1).trim();
            parseNumber(name, digits); // same validation as any number
            // Exact decimal shift, then one rounding: "6.12%" gives the same double as "0.0612"
            // (dividing the double 6.12 by 100 would not).
            return new java.math.BigDecimal(digits).movePointLeft(2).doubleValue();
        }
        return parseNumber(name, v);
    }

    private static final Pattern ISO =
            Pattern.compile("(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?:[T ]00:00(?::00(?:\\.0+)?)?Z?)?");
    private static final Pattern COMPACT = Pattern.compile("(\\d{4})(\\d{2})(\\d{2})");
    private static final Pattern DAY_FIRST = Pattern.compile("(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})");
    private static final Pattern MONTH_NAME = Pattern.compile("(\\d{1,2})[-/ ]([A-Za-z]{3,9})[-/ ,]+(\\d{4})");
    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug",
            "sep", "oct", "nov", "dec");

    /**
     * Accepted date forms (all checked for a real calendar date):
     * {@code 2026-12-04} (ISO, preferred), {@code 2026/12/04}, {@code 20261204},
     * {@code 2026-12-04T00:00:00}, {@code 04-Dec-2026} / {@code 4 December 2026}, and day-first
     * {@code 04-12-2026} / {@code 04/12/2026} / {@code 04.12.2026} (Indian and European order). A day-first
     * form whose second number is above 12 is month-first (US) data and is rejected, never reinterpreted.
     */
    static LocalDate parseDate(String name, String raw) {
        String v = raw.trim();
        try {
            Matcher m = ISO.matcher(v);
            if (m.matches()) {
                return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            }
            m = COMPACT.matcher(v);
            if (m.matches()) {
                return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            }
            m = DAY_FIRST.matcher(v);
            if (m.matches()) {
                int a = Integer.parseInt(m.group(1));
                int b = Integer.parseInt(m.group(2));
                if (b > 12 && a <= 12) {
                    throw new IllegalArgumentException("field '" + name + "': '" + v
                            + "' looks month-first (US order); dates are read day-first, so use yyyy-MM-dd");
                }
                return LocalDate.of(Integer.parseInt(m.group(3)), b, a);
            }
            m = MONTH_NAME.matcher(v);
            if (m.matches()) {
                String mon = m.group(2).toLowerCase(Locale.ROOT);
                int month = MONTHS.indexOf(mon.substring(0, 3)) + 1;
                boolean fullOk = mon.length() == 3 || java.time.Month.of(Math.max(month, 1)).name()
                        .toLowerCase(Locale.ROOT).equals(mon) || (month == 9 && mon.equals("sept"));
                if (month > 0 && fullOk) {
                    return LocalDate.of(Integer.parseInt(m.group(3)), month, Integer.parseInt(m.group(1)));
                }
            }
        } catch (java.time.DateTimeException e) {
            throw new IllegalArgumentException("field '" + name + "': '" + v + "' is not a valid date", e);
        }
        throw new IllegalArgumentException("field '" + name + "': '" + v
                + "' is not a valid date (use yyyy-MM-dd, e.g. 2026-12-04)");
    }

    public boolean bool(String name, boolean dflt) {
        if (!has(name)) {
            return dflt;
        }
        String v = text(name).toLowerCase(Locale.ROOT);
        return switch (v) {
            case "true", "yes", "y", "1" -> true;
            case "false", "no", "n", "0" -> false;
            default -> throw new IllegalArgumentException("field '" + name + "': '" + v + "' is not a boolean");
        };
    }

    /** Parses with {@code parser}, prefixing any error with the field name. */
    public <T> T parsed(String name, Function<String, T> parser) {
        String v = text(name);
        try {
            return parser.apply(v);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("field '" + name + "': " + e.getMessage(), e);
        }
    }

    public <T> T parsed(String name, Function<String, T> parser, T dflt) {
        return has(name) ? parsed(name, parser) : dflt;
    }

    static double parseNumber(String name, String v) {
        if (!DECIMAL.matcher(v).matches()) {
            throw new IllegalArgumentException("field '" + name + "': '" + v + "' is not a decimal number");
        }
        double d = Double.parseDouble(v);
        if (!Double.isFinite(d)) {
            throw new IllegalArgumentException("field '" + name + "': '" + v + "' is out of range");
        }
        return d;
    }
}
