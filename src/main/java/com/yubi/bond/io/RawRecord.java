package com.yubi.bond.io;

import java.util.Map;

/**
 * One input record as text, before any interpretation. Both CSV rows and JSON objects become this,
 * so CSV and JSON term sheets go through exactly the same parsing and validation.
 *
 * @param line           1-based source line (CSV row line, or the line where the JSON object starts)
 * @param fields         field name to raw text (empty map if {@code structuralError} is set)
 * @param structuralError why the record could not even be split into fields, or null
 */
public record RawRecord(int line, Map<String, String> fields, String structuralError) {
    public RawRecord {
        fields = Map.copyOf(fields);
    }
}
