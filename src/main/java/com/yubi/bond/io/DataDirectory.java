package com.yubi.bond.io;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Finds the inputs in a data directory, so {@code run --data DIR} works on folders that do not use
 * the sample file names.
 *
 * <ol>
 *   <li>The standard names win: {@code bonds.csv} / {@code bonds.json}, {@code calendars.json},
 *       {@code market.json}, {@code demand.csv}.</li>
 *   <li>For a role still missing, every other {@code .csv}, {@code .tsv} or {@code .json} file (top level,
 *       sorted by name) is classified by content: a JSON object with {@code calendars} is a calendar
 *       file, one with {@code snapshot_id} or {@code instruments} is market data; a CSV whose header
 *       resolves to a demand price and quantity column is demand data; anything else is a term-sheet
 *       file.</li>
 *   <li>Two candidates for the same role is an error naming both: the engine never guesses between
 *       files. Each choice is reported in {@link Found#notes()}.</li>
 * </ol>
 */
public final class DataDirectory {

    /** Paths per role (null when absent) and how each was chosen. */
    public record Found(Path bonds, Path calendars, Path market, Path demand, List<String> notes) {
        public Found {
            notes = List.copyOf(notes);
        }
    }

    private static final Map<String, String> STANDARD = Map.of(
            "bonds.csv", "term_sheets", "bonds.json", "term_sheets", "calendars.json", "calendars",
            "market.json", "market_data", "demand.csv", "demand");

    private DataDirectory() {
    }

    public static Found scan(Path dir) {
        if (!Files.isDirectory(dir)) {
            throw new InputFormatException(dir + " is not a directory");
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException e) {
            throw new InputFormatException("cannot list " + dir + ": " + e.getMessage(), e);
        }
        Map<String, Path> chosen = new TreeMap<>();
        Map<String, List<Path>> candidates = new TreeMap<>();
        for (String std : List.of("bonds.csv", "bonds.json", "calendars.json", "market.json", "demand.csv")) {
            Path p = dir.resolve(std);
            if (Files.isRegularFile(p)) {
                chosen.putIfAbsent(STANDARD.get(std), p);
            }
        }
        for (Path p : files) {
            String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
            if (STANDARD.containsKey(name) || !(name.endsWith(".csv") || name.endsWith(".tsv")
                    || name.endsWith(".json"))) {
                continue;
            }
            String role = classify(p, name);
            if (!chosen.containsKey(role)) {
                candidates.computeIfAbsent(role, k -> new ArrayList<>()).add(p);
            }
        }
        List<String> notes = new ArrayList<>();
        for (Map.Entry<String, List<Path>> e : candidates.entrySet()) {
            if (e.getValue().size() > 1) {
                throw new InputFormatException(dir + ": several files look like " + e.getKey() + " "
                        + e.getValue().stream().map(x -> x.getFileName().toString()).toList()
                        + "; keep one, or name it as in data/README.md");
            }
            Path p = e.getValue().get(0);
            chosen.put(e.getKey(), p);
            notes.add("using " + p.getFileName() + " as " + e.getKey() + " (detected from its content)");
        }
        if (!chosen.containsKey("term_sheets")) {
            throw new InputFormatException(dir + " has no term-sheet file (bonds.csv, bonds.json, or another "
                    + ".csv/.tsv/.json with bond fields)");
        }
        return new Found(chosen.get("term_sheets"), chosen.get("calendars"), chosen.get("market_data"),
                chosen.get("demand"), notes);
    }

    private static String classify(Path p, String name) {
        String text;
        try {
            text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "term_sheets"; // reported properly when it is read
        }
        if (name.endsWith(".json")) {
            try {
                JsonNode root = Json.MAPPER.readTree(text);
                if (root != null && root.isObject()) {
                    if (root.has("calendars")) {
                        return "calendars";
                    }
                    if (root.has("snapshot_id") || root.has("instruments")) {
                        return "market_data";
                    }
                }
            } catch (IOException e) {
                // malformed: treat as term sheets, whose reader reports the problem
            }
            return "term_sheets";
        }
        try {
            return DemandReader.columns(CsvReader.parse(text).header()) != null ? "demand" : "term_sheets";
        } catch (IllegalArgumentException e) {
            return "term_sheets";
        }
    }
}
