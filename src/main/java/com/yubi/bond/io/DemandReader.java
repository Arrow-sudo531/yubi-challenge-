package com.yubi.bond.io;

import com.yubi.bond.elasticity.DemandObservation;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads demand observations: CSV with a price and a quantity column (any header style; aliases
 * such as {@code unit_price}, {@code qty}, {@code units_sold}, {@code volume}). Other columns are
 * ignored and named in the notes. Lines starting with {@code #}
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

    static final List<String> PRICE = List.of("price", "unit_price", "avg_price", "average_price", "selling_price", "p");
    static final List<String> QUANTITY = List.of("quantity", "qty", "units", "units_sold", "volume", "demand",
            "sales", "quantity_sold", "q");

    private DemandReader() {
    }

    /**
     * Header names of the price and quantity columns (normalised), or null if there is not exactly one
     * of each.
     */
    static String[] columns(List<String> header) {
        List<String> prices = header.stream().filter(PRICE::contains).toList();
        List<String> quantities = header.stream().filter(QUANTITY::contains).toList();
        return prices.size() == 1 && quantities.size() == 1 ? new String[] {prices.get(0), quantities.get(0)} : null;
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
        String[] cols = columns(table.header());
        if (cols == null) {
            throw new InputFormatException(file.name() + ": need exactly one price column (" + PRICE
                    + ") and one quantity column (" + QUANTITY + "); got " + table.header());
        }
        for (String h : table.header()) {
            if (!h.equals(cols[0]) && !h.equals(cols[1])) {
                notes.add("reader: column '" + h + "' ignored");
            }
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
                obs.add(new DemandObservation(f.number(cols[0]), f.number(cols[1])));
            } catch (IllegalArgumentException e) {
                rejected.add(new RowError(row.line(), e.getMessage()));
            }
        }
        return new Demand(notes, obs, rejected);
    }
}
