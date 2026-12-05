package com.yubi.bond.io;

import com.fasterxml.jackson.databind.JsonNode;
import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.curve.CurveInstrument;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.schedule.Frequency;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a versioned market-data snapshot:
 * <pre>
 * {"snapshot_id": "...", "label": "...", "reference_date": "2026-12-04", "calendar": "NAME",
 *  "instruments": [
 *    {"type": "DEPOSIT",  "id": "D3M", "maturity": "2027-03-04", "rate": 0.05, "day_count": "ACT/360"},
 *    {"type": "PAR_BOND", "id": "B2Y", "maturity": "2028-12-04", "coupon_rate": 0.052,
 *     "frequency": "SEMIANNUAL", "day_count": "30/360", "payment_convention": "MODIFIED_FOLLOWING"}]}
 * </pre>
 *
 * <p>The header (snapshot_id, reference_date) must be valid or the file is rejected. Instrument problems
 * do not abort the run: they are reported as {@link Snapshot#instrumentError()}, the curve is then
 * unavailable, and bonds are still priced from their own quotes.
 */
public final class MarketDataReader {

    /**
     * @param instruments     parsed instruments (empty if {@code instrumentError} is set)
     * @param instrumentError why the instruments could not be read, or null
     */
    public record Snapshot(String snapshotId, String label, LocalDate referenceDate, String calendar,
                           List<CurveInstrument> instruments, String instrumentError) {
        public Snapshot {
            instruments = List.copyOf(instruments);
        }
    }

    private MarketDataReader() {
    }

    public static Snapshot read(InputFile file) {
        JsonNode root;
        try {
            root = Json.MAPPER.readTree(file.text());
        } catch (IOException e) {
            throw new InputFormatException(file.name() + ": malformed JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new InputFormatException(file.name() + ": expected a JSON object");
        }
        String snapshotId;
        LocalDate ref;
        try {
            snapshotId = CalendarReader.text(root, "snapshot_id");
            ref = LocalDate.parse(CalendarReader.text(root, "reference_date"));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new InputFormatException(file.name() + ": " + e.getMessage(), e);
        }
        String label = root.hasNonNull("label") ? root.get("label").asText() : "";
        String calendar = root.hasNonNull("calendar") ? root.get("calendar").asText().trim()
                : CalendarReader.WEEKENDS_ONLY;
        List<CurveInstrument> list = new ArrayList<>();
        try {
            JsonNode arr = CalendarReader.array(root, "instruments");
            for (int i = 0; i < arr.size(); i++) {
                try {
                    list.add(instrument(arr.get(i)));
                } catch (IllegalArgumentException | DateTimeParseException e) {
                    throw new IllegalArgumentException("instruments[" + i + "]: " + e.getMessage(), e);
                }
            }
        } catch (IllegalArgumentException e) {
            return new Snapshot(snapshotId, label, ref, calendar, List.of(), e.getMessage());
        }
        return new Snapshot(snapshotId, label, ref, calendar, list, null);
    }

    private static CurveInstrument instrument(JsonNode n) {
        if (n == null || !n.isObject()) {
            throw new IllegalArgumentException("not a JSON object");
        }
        Fields f = new Fields(asText(n));
        String type = f.text("type").toUpperCase(Locale.ROOT);
        return switch (type) {
            case "DEPOSIT" -> {
                known(n, "type", "id", "maturity", "rate", "day_count");
                yield new CurveInstrument.Deposit(f.text("id"), f.date("maturity"), f.number("rate"),
                        f.parsed("day_count", DayCount::fromLabel));
            }
            case "PAR_BOND" -> {
                known(n, "type", "id", "maturity", "coupon_rate", "frequency", "day_count", "payment_convention");
                yield new CurveInstrument.ParBond(f.text("id"), f.date("maturity"), f.number("coupon_rate"),
                        f.parsed("frequency", Frequency::parse), f.parsed("day_count", DayCount::fromLabel),
                        f.parsed("payment_convention", BusinessDayConvention::parse, BusinessDayConvention.FOLLOWING));
            }
            default -> throw new IllegalArgumentException("type must be DEPOSIT or PAR_BOND; got '" + type + "'");
        };
    }

    private static void known(JsonNode n, String... allowed) {
        List<String> ok = List.of(allowed);
        for (Iterator<String> it = n.fieldNames(); it.hasNext(); ) {
            String k = it.next();
            if (!ok.contains(k)) {
                throw new IllegalArgumentException("unknown field '" + k + "'; accepted: " + ok);
            }
        }
    }

    private static Map<String, String> asText(JsonNode n) {
        Map<String, String> m = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : n.properties()) {
            if (!e.getValue().isValueNode()) {
                throw new IllegalArgumentException("field '" + e.getKey() + "' must be a string or number");
            }
            if (!e.getValue().isNull()) {
                m.put(e.getKey(), e.getValue().asText());
            }
        }
        return m;
    }
}
