package com.yubi.bond.io;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Typed, strict access to a record's text fields. Every problem raises {@link IllegalArgumentException}
 * naming the field, so a bad record gets a precise per-record error.
 *
 * <p>Numbers must be plain decimals ({@code -12.5}, {@code 0.0425}, {@code 1e-3}); NaN, Infinity, hex
 * and thousands separators are rejected. Dates must be ISO {@code yyyy-MM-dd}. Empty means absent.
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
        String v = text(name);
        try {
            return LocalDate.parse(v);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("field '" + name + "': '" + v + "' is not a valid yyyy-MM-dd date", e);
        }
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
