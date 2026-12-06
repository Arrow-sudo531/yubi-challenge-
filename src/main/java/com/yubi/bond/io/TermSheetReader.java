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
 * <p>Field names are resolved by {@link FieldNames}: any header style and the documented aliases are
 * accepted. A name that looks like a misspelling of a known field (say {@code stub_tpye}) is never
 * ignored, because the field would silently fall back to its default and misprice: in CSV it rejects
 * the file, in JSON that record. A column unrelated to any field ({@code issuer}, {@code rating}) is
 * ignored and reported in {@link Result#warnings()}.
 */
public final class TermSheetReader {

    /** Every accepted field. See data/README.md for meaning, defaults and units. */
    public static final Set<String> FIELDS = Set.of(
            "id", "coupon_rate", "issue_date", "maturity_date", "frequency", "day_count", "stub_type",
            "end_of_month", "payment_convention", "calendar", "adjust_accrual", "redemption",
            "settlement_date", "quote_type", "quote_value", "clean_price", "dirty_price", "yield",
            "amortization", "call_schedule", "put_schedule");

    /** Records plus file-level warnings (ignored columns), in a fixed order. */
    public record Result(List<RawRecord> records, List<String> warnings) {
        public Result {
            records = List.copyOf(records);
            warnings = List.copyOf(warnings);
        }
    }

    private TermSheetReader() {
    }

    public static Result read(InputFile file) {
        String lower = file.name().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".csv") || lower.endsWith(".tsv") || lower.endsWith(".txt")) {
            return readCsv(file);
        }
        if (lower.endsWith(".json")) {
            return readJson(file);
        }
        throw new InputFormatException(file.name() + ": term sheets must be .csv, .tsv or .json");
    }

    /**
     * Maps header names to canonical fields. Exact names win over aliases; a second column for a field
     * that is already supplied is ignored with a warning.
     *
     * @return canonical name per column (null = ignored)
     * @throws IllegalArgumentException naming every probable misspelling
     */
    static String[] mapHeader(List<String> header, List<String> warnings) {
        FieldNames.Resolution[] res = new FieldNames.Resolution[header.size()];
        List<String> typos = new ArrayList<>();
        for (int i = 0; i < header.size(); i++) {
            res[i] = FieldNames.resolve(header.get(i), FIELDS);
            if (res[i].nearMiss() != null) {
                typos.add("'" + header.get(i) + "' (did you mean '" + res[i].nearMiss() + "'?)");
            }
        }
        if (!typos.isEmpty()) {
            throw new IllegalArgumentException("unknown field(s) " + String.join(", ", typos)
                    + "; probable misspellings are rejected rather than defaulted. Accepted: "
                    + new TreeSet<>(FIELDS));
        }
        String[] canonical = new String[header.size()];
        Map<String, String> taken = new LinkedHashMap<>();
        for (int pass = 0; pass < 2; pass++) { // pass 0: exact names, pass 1: aliases and other spellings
            for (int i = 0; i < header.size(); i++) {
                String c = res[i].canonical();
                if (c == null || (pass == 0) != c.equals(FieldNames.normalise(header.get(i)))) {
                    continue;
                }
                if (taken.containsKey(c)) {
                    warnings.add("column '" + header.get(i) + "' ignored: field '" + c + "' already given by column '"
                            + taken.get(c) + "'");
                } else {
                    taken.put(c, header.get(i));
                    canonical[i] = c;
                }
            }
        }
        for (int i = 0; i < header.size(); i++) {
            if (res[i].ignored()) {
                warnings.add("column '" + header.get(i) + "' ignored: not a term-sheet field");
            } else if (canonical[i] != null && !canonical[i].equals(FieldNames.normalise(header.get(i)))) {
                warnings.add("column '" + header.get(i) + "' read as '" + canonical[i] + "'");
            }
        }
        return canonical;
    }

    static Result readCsv(InputFile file) {
        CsvReader.Table table;
        String[] canonical;
        List<String> warnings = new ArrayList<>();
        try {
            table = CsvReader.parse(file.text());
            canonical = mapHeader(table.header(), warnings);
        } catch (IllegalArgumentException e) {
            throw new InputFormatException(file.name() + ": " + e.getMessage(), e);
        }
        List<RawRecord> out = new ArrayList<>(table.rows().size());
        for (CsvReader.Row row : table.rows()) {
            if (!row.ok()) {
                out.add(new RawRecord(row.line(), Map.of(), row.error()));
                continue;
            }
            Map<String, String> fields = new LinkedHashMap<>();
            for (int c = 0; c < canonical.length; c++) {
                if (canonical[c] != null) {
                    fields.put(canonical[c], row.fields().get(table.header().get(c)));
                }
            }
            out.add(new RawRecord(row.line(), fields, null));
        }
        return new Result(out, warnings.stream().map(w -> file.name() + ": " + w).toList());
    }

    static Result readJson(InputFile file) {
        List<RawRecord> out = new ArrayList<>();
        Set<String> warnings = new TreeSet<>();
        try (JsonParser p = Json.MAPPER.createParser(file.text())) {
            JsonToken first = p.nextToken();
            boolean wrapped = false;
            if (first == JsonToken.START_OBJECT) {
                // Also accept {"bonds": [...]} (any single array-valued key).
                JsonToken t = p.nextToken();
                if (t != JsonToken.FIELD_NAME || p.nextToken() != JsonToken.START_ARRAY) {
                    throw new InputFormatException(file.name()
                            + ": expected a JSON array of term-sheet objects, or an object with one array field");
                }
                wrapped = true;
            } else if (first != JsonToken.START_ARRAY) {
                throw new InputFormatException(file.name() + ": expected a JSON array of term-sheet objects");
            }
            JsonToken t;
            while ((t = p.nextToken()) != JsonToken.END_ARRAY) {
                if (t == null) {
                    throw new InputFormatException(file.name() + ": unexpected end of JSON");
                }
                int line = p.currentTokenLocation().getLineNr();
                JsonNode node = Json.MAPPER.readTree(p);
                out.add(toRaw(node, line, warnings));
            }
            if (wrapped && p.nextToken() != JsonToken.END_OBJECT) {
                throw new InputFormatException(file.name() + ": the wrapping object must have exactly one field");
            }
            if (p.nextToken() != null) {
                throw new InputFormatException(file.name() + ": trailing content after the JSON array");
            }
        } catch (IOException e) {
            throw new InputFormatException(file.name() + ": malformed JSON: " + e.getMessage(), e);
        }
        return new Result(out, warnings.stream().map(w -> file.name() + ": " + w).toList());
    }

    private static RawRecord toRaw(JsonNode node, int line, Set<String> fileWarnings) {
        if (!node.isObject()) {
            return new RawRecord(line, Map.of(), "array element is not a JSON object");
        }
        List<String> keys = new ArrayList<>();
        List<JsonNode> values = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : node.properties()) {
            keys.add(e.getKey());
            values.add(e.getValue());
        }
        String[] canonical;
        List<String> warnings = new ArrayList<>();
        try {
            canonical = mapHeader(keys, warnings);
        } catch (IllegalArgumentException e) {
            return new RawRecord(line, Map.of(), e.getMessage());
        }
        fileWarnings.addAll(warnings);
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            String key = canonical[i];
            JsonNode v = values.get(i);
            if (key == null || v.isNull()) {
                continue;
            }
            if (v.isValueNode()) {
                fields.put(key, v.asText());
            } else if (v.isArray() && Schedules.FIELDS.contains(key)) {
                String text = Schedules.fromJson(key, v);
                if (text == null) {
                    return new RawRecord(line, Map.of(), "field '" + key
                            + "' must be an array of {\"date\", \"" + Schedules.valueName(key) + "\"} objects");
                }
                fields.put(key, text);
            } else {
                return new RawRecord(line, Map.of(), "field '" + key + "' must be a string, number or boolean");
            }
        }
        return new RawRecord(line, fields, null);
    }
}
