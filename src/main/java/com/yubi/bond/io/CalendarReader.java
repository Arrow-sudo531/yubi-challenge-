package com.yubi.bond.io;

import com.fasterxml.jackson.databind.JsonNode;
import com.yubi.bond.calendar.HolidayCalendar;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Reads holiday calendars (input data, never built into the code):
 * <pre>
 * {"calendars": [{"name": "X", "weekend": ["SATURDAY","SUNDAY"], "coverage_start": "2020-01-01",
 *                 "coverage_end": "2060-12-31", "holidays": ["2026-12-25", ...]}]}
 * </pre>
 * Any error rejects the whole file: a half-loaded calendar would silently shift payment dates.
 * The built-in WEEKENDS_ONLY calendar is always added and cannot be redefined.
 */
public final class CalendarReader {

    public static final String WEEKENDS_ONLY = "WEEKENDS_ONLY";

    private CalendarReader() {
    }

    /** Only the built-in calendar. */
    public static Map<String, HolidayCalendar> builtIn() {
        Map<String, HolidayCalendar> m = new TreeMap<>();
        m.put(WEEKENDS_ONLY, HolidayCalendar.weekendsOnly());
        return m;
    }

    public static Map<String, HolidayCalendar> read(InputFile file) {
        JsonNode root;
        try {
            root = Json.MAPPER.readTree(file.text());
        } catch (IOException e) {
            throw new InputFormatException(file.name() + ": malformed JSON: " + e.getMessage(), e);
        }
        JsonNode list = root == null ? null : root.get("calendars");
        if (list == null || !list.isArray()) {
            throw new InputFormatException(file.name() + ": expected {\"calendars\": [...]}");
        }
        Map<String, HolidayCalendar> out = builtIn();
        for (int i = 0; i < list.size(); i++) {
            JsonNode c = list.get(i);
            String where = file.name() + ": calendars[" + i + "]";
            try {
                String name = text(c, "name");
                if (out.containsKey(name)) {
                    throw new IllegalArgumentException("calendar '" + name + "' is defined twice or is built in");
                }
                List<DayOfWeek> weekend = new ArrayList<>();
                for (JsonNode d : array(c, "weekend")) {
                    weekend.add(DayOfWeek.valueOf(d.asText().trim().toUpperCase(Locale.ROOT)));
                }
                List<LocalDate> holidays = new ArrayList<>();
                for (JsonNode d : array(c, "holidays")) {
                    holidays.add(LocalDate.parse(d.asText()));
                }
                out.put(name, HolidayCalendar.of(name, weekend, holidays,
                        LocalDate.parse(text(c, "coverage_start")), LocalDate.parse(text(c, "coverage_end"))));
            } catch (IllegalArgumentException | DateTimeParseException e) {
                throw new InputFormatException(where + ": " + e.getMessage(), e);
            }
        }
        return out;
    }

    static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        if (v == null || !v.isTextual() || v.asText().isBlank()) {
            throw new IllegalArgumentException("missing or non-text field '" + field + "'");
        }
        return v.asText().trim();
    }

    static JsonNode array(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || !v.isArray()) {
            throw new IllegalArgumentException("missing array field '" + field + "'");
        }
        return v;
    }
}
