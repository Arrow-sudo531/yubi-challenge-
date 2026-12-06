package com.yubi.bond.io;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal RFC 4180-style CSV reader that keeps line numbers.
 *
 * <ul>
 *   <li>First non-comment line is the header; names are normalised by {@link FieldNames#normalise}
 *       (trimmed, BOM removed, camelCase split, lower snake case).</li>
 *   <li>Fields are comma-separated (semicolon or tab if the header has no comma); double-quoted fields may contain commas and doubled quotes ("").
 *       Quoted fields cannot span lines.</li>
 *   <li>Blank lines and lines starting with {@code #} are skipped (sample files use # for labels).</li>
 *   <li>A row with the wrong number of fields or an unterminated quote is returned as an error row,
 *       so the caller can report it and keep going.</li>
 * </ul>
 */
public final class CsvReader {

    /** One data row: either fields keyed by header name, or the reason it could not be split. */
    public record Row(int line, Map<String, String> fields, String error) {
        public boolean ok() {
            return error == null;
        }
    }

    /** Parsed file: normalised header names and the data rows. */
    public record Table(List<String> header, List<Row> rows) {
        public Table {
            header = List.copyOf(header);
            rows = List.copyOf(rows);
        }
    }

    private CsvReader() {
    }

    /** @throws IllegalArgumentException if there is no header or the header is malformed */
    public static Table parse(String text) {
        String[] lines = text.split("\r?\n", -1);
        List<String> header = null;
        List<Row> rows = new ArrayList<>();
        char delimiter = ',';
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            int lineNo = i + 1;
            if (raw.isBlank() || raw.stripLeading().startsWith("#")) {
                continue;
            }
            if (header == null) {
                delimiter = detectDelimiter(raw);
                List<String> h = split(raw, delimiter);
                if (h == null) {
                    throw new IllegalArgumentException("line " + lineNo + ": malformed CSV header");
                }
                header = h.stream().map(FieldNames::normalise).toList();
                if (header.stream().distinct().count() != header.size()) {
                    throw new IllegalArgumentException("line " + lineNo + ": duplicate column names in header");
                }
                continue;
            }
            List<String> values = split(raw, delimiter);
            if (values == null) {
                rows.add(new Row(lineNo, Map.of(), "unterminated quoted field"));
            } else if (values.size() != header.size()) {
                rows.add(new Row(lineNo, Map.of(), "expected " + header.size() + " fields, found " + values.size()));
            } else {
                Map<String, String> m = new LinkedHashMap<>();
                for (int c = 0; c < header.size(); c++) {
                    m.put(header.get(c), values.get(c).trim());
                }
                rows.add(new Row(lineNo, m, null));
            }
        }
        if (header == null) {
            throw new IllegalArgumentException("CSV has no header line");
        }
        return new Table(header, rows);
    }

    /** Comma, unless the header has no comma but has a semicolon or tab (common spreadsheet exports). */
    static char detectDelimiter(String headerLine) {
        if (headerLine.indexOf(',') >= 0) {
            return ',';
        }
        if (headerLine.indexOf(';') >= 0) {
            return ';';
        }
        return headerLine.indexOf('\t') >= 0 ? '\t' : ',';
    }

    static List<String> split(String line) {
        return split(line, ',');
    }

    /** Splits one line; null if a quote is not terminated. */
    static List<String> split(String line, char delimiter) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        cur.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == delimiter) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (inQuotes) {
            return null;
        }
        out.add(cur.toString());
        return out;
    }
}
