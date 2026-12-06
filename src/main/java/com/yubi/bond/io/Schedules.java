package com.yubi.bond.io;

import com.fasterxml.jackson.databind.JsonNode;
import com.yubi.bond.instrument.DatedAmount;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Text form of the dated schedules on a term sheet: {@code amortization} (principal repaid, per 100
 * original face), {@code call_schedule} and {@code put_schedule} (exercise price per 100 of outstanding
 * face).
 *
 * <p>CSV: {@code 2029-06-15:101.5;2030-06-15:100} (items separated by {@code ;} or {@code |}, date and value
 * by {@code :} or {@code =}). JSON: the same string, or an array of {@code {"date": ..., "price": ...}}
 * ({@code "amount"} for amortization) objects.
 */
final class Schedules {

    static final Set<String> FIELDS = Set.of("amortization", "call_schedule", "put_schedule");

    private Schedules() {
    }

    static String valueName(String field) {
        return field.equals("amortization") ? "amount" : "price";
    }

    /** Parses the text form; dates accept the same formats as every other date field. */
    static List<DatedAmount> parse(String field, String text) {
        List<DatedAmount> out = new ArrayList<>();
        for (String item : text.trim().split("\\s*[;|]\\s*")) {
            if (item.isBlank()) {
                continue;
            }
            String[] kv = item.trim().split("\\s*[:=]\\s*");
            if (kv.length != 2) {
                throw new IllegalArgumentException("field '" + field + "': item '" + item
                        + "' must be date:" + valueName(field) + " (e.g. 2029-06-15:100)");
            }
            LocalDate d = Fields.parseDate(field, kv[0]);
            double v = Fields.parseNumber(field, kv[1]);
            out.add(new DatedAmount(d, v));
        }
        return out;
    }

    /** Converts a JSON array of {date, price|amount} objects to the text form; null if malformed. */
    static String fromJson(String field, JsonNode array) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode item : array) {
            JsonNode d = item.get("date");
            JsonNode v = item.get(valueName(field));
            if (!item.isObject() || item.size() != 2 || d == null || v == null || !d.isValueNode() || !v.isValueNode()) {
                return null;
            }
            if (!sb.isEmpty()) {
                sb.append(';');
            }
            sb.append(d.asText()).append(':').append(v.asText());
        }
        return sb.toString();
    }
}
