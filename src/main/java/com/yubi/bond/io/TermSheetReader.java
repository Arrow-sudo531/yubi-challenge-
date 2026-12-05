package com.yubi.bond.io;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads term sheets from CSV ({@code .csv}) or JSON ({@code .json}) into {@link RawRecord}s.
 *
 * <p>Unknown field names are never ignored: a misspelt optional column (say {@code stubtype}) would
 * otherwise silently fall back to its default and misprice. In CSV an unknown header column rejects
 * the file; in JSON an unknown key rejects that record.
 */
public final class TermSheetReader {

    /** Every accepted field. See data/README.md for meaning, defaults and units. */
    public static final Set<String> FIELDS = Set.of(
            "id", "coupon_rate", "issue_date", "maturity_date", "frequency", "day_count", "stub_type",
            "end_of_month", "payment_convention", "calendar", "adjust_accrual", "redemption",
            "settlement_date", "quote_type", "quote_value");

    private TermSheetReader() {
    }

    public static List<RawRecord> read(InputFile file) {
        String lower = file.name().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".csv")) {
            return readCsv(file);
        }
        if (lower.endsWith(".json")) {
            return readJson(file);
        }
        throw new InputFormatException(file.name() + ": term sheets must be .csv or .json");
    }

    static List<RawRecord> readCsv(InputFile file) {
        CsvReader.Table table;
        try {
            table = CsvReader.parse(file.text());
        } catch (IllegalArgumentException e) {
            throw new InputFormatException(file.name() + ": " + e.getMessage(), e);
        }
        Set<String> unknown = new TreeSet<>(table.header());
        unknown.removeAll(FIELDS);
        if (!unknown.isEmpty()) {
            throw new InputFormatException(file.name() + ": unknown column(s) " + unknown
                    + "; accepted: " + new TreeSet<>(FIELDS));
        }
        List<RawRecord> out = new ArrayList<>(table.rows().size());
        for (CsvReader.Row row : table.rows()) {
            out.add(row.ok() ? new RawRecord(row.line(), row.fields(), null)
                    : new RawRecord(row.line(), Map.of(), row.error()));
        }
        return out;
    }

    static List<RawRecord> readJson(InputFile file) {
        List<RawRecord> out = new ArrayList<>();
        try (JsonParser p = Json.MAPPER.createParser(file.text())) {
            if (p.nextToken() != JsonToken.START_ARRAY) {
                throw new InputFormatException(file.name() + ": expected a JSON array of term-sheet objects");
            }
            JsonToken t;
            while ((t = p.nextToken()) != JsonToken.END_ARRAY) {
                if (t == null) {
                    throw new InputFormatException(file.name() + ": unexpected end of JSON");
                }
                int line = p.currentTokenLocation().getLineNr();
                JsonNode node = Json.MAPPER.readTree(p);
                out.add(toRaw(node, line));
            }
            if (p.nextToken() != null) {
                throw new InputFormatException(file.name() + ": trailing content after the JSON array");
            }
        } catch (IOException e) {
            throw new InputFormatException(file.name() + ": malformed JSON: " + e.getMessage(), e);
        }
        return out;
    }

    private static RawRecord toRaw(JsonNode node, int line) {
        if (!node.isObject()) {
            return new RawRecord(line, Map.of(), "array element is not a JSON object");
        }
        Map<String, String> fields = new LinkedHashMap<>();
        Set<String> unknown = new TreeSet<>();
        for (Map.Entry<String, JsonNode> e : node.properties()) {
            String key = e.getKey().trim().toLowerCase(Locale.ROOT);
            JsonNode v = e.getValue();
            if (!FIELDS.contains(key)) {
                unknown.add(e.getKey());
            } else if (v.isNull()) {
                continue;
            } else if (v.isValueNode()) {
                fields.put(key, v.asText());
            } else {
                return new RawRecord(line, Map.of(), "field '" + key + "' must be a string, number or boolean");
            }
        }
        if (!unknown.isEmpty()) {
            return new RawRecord(line, Map.of(), "unknown field(s) " + unknown);
        }
        return new RawRecord(line, fields, null);
    }
}
