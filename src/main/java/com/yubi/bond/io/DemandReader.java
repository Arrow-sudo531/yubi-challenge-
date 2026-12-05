package com.yubi.bond.io;

import com.yubi.bond.elasticity.DemandObservation;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads demand observations: CSV with columns {@code price,quantity}. Lines starting with {@code #}
 * are notes and are copied to the output (sample files use them to label data as SYNTHETIC).
 * Bad rows are reported individually and left out of the regression; the output states how many
 * rows were used, so nothing is dropped silently.
 */
public final class DemandReader {

    public record RowError(int line, String message) {
    }

    public record Demand(List<String> notes, List<DemandObservation> observations, List<RowError> rejected) {
        public Demand {
            notes = List.copyOf(notes);
            observations = List.copyOf(observations);
            rejected = List.copyOf(rejected);
        }
    }

    private DemandReader() {
    }

    public static Demand read(InputFile file) {
        List<String> notes = new ArrayList<>();
        for (String line : file.text().split("\r?\n")) {
            String s = line.strip();
            if (s.startsWith("#")) {
                notes.add(s.substring(1).strip());
            }
        }
        CsvReader.Table table;
        try {
            table = CsvReader.parse(file.text());
        } catch (IllegalArgumentException e) {
            throw new InputFormatException(file.name() + ": " + e.getMessage(), e);
        }
        Set<String> cols = new TreeSet<>(table.header());
        if (!cols.equals(Set.of("price", "quantity"))) {
            throw new InputFormatException(file.name() + ": columns must be price,quantity; got " + cols);
        }
        List<DemandObservation> obs = new ArrayList<>();
        List<RowError> rejected = new ArrayList<>();
        for (CsvReader.Row row : table.rows()) {
            if (!row.ok()) {
                rejected.add(new RowError(row.line(), row.error()));
                continue;
            }
            try {
                Fields f = new Fields(row.fields());
                obs.add(new DemandObservation(f.number("price"), f.number("quantity")));
            } catch (IllegalArgumentException e) {
                rejected.add(new RowError(row.line(), e.getMessage()));
            }
        }
        return new Demand(notes, obs, rejected);
    }
}
