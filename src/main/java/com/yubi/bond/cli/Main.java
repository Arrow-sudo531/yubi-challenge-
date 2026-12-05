package com.yubi.bond.cli;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.curve.CurveBootstrapper;
import com.yubi.bond.elasticity.ElasticityEstimator;
import com.yubi.bond.engine.BatchEngine;
import com.yubi.bond.engine.BondRecord;
import com.yubi.bond.engine.BondResult;
import com.yubi.bond.io.BondRecordParser;
import com.yubi.bond.io.CalendarReader;
import com.yubi.bond.io.DemandReader;
import com.yubi.bond.io.InputFile;
import com.yubi.bond.io.InputFormatException;
import com.yubi.bond.io.MarketDataReader;
import com.yubi.bond.io.ReportWriter;
import com.yubi.bond.io.TermSheetReader;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Command-line entry point.
 *
 * <pre>
 *   run        --data DIR [--out FILE] [--threads N] [--strict]
 *              DIR/bonds.csv (or .json) + calendars.json + market.json + demand.csv, each if present
 *   price      --bonds FILE [--calendars FILE] [--market FILE] [--out FILE] [--threads N] [--strict]
 *   elasticity --demand FILE [--out FILE]
 *   version
 * </pre>
 *
 * Exit codes: 0 success (per-record failures are reported in the output, not fatal);
 * 1 with {@code --strict} if any record failed; 2 usage error; 3 an input file is unusable.
 */
public final class Main {

    public static final String ENGINE_NAME = "yubi-bond-engine";
    public static final String ENGINE_VERSION = "1.0.0";

    static final int EXIT_OK = 0;
    static final int EXIT_RECORD_FAILURES = 1;
    static final int EXIT_USAGE = 2;
    static final int EXIT_INPUT = 3;

    private static final String USAGE = String.join("\n",
            "Usage:",
            "  bond-engine run        --data DIR [--out FILE] [--threads N] [--strict]",
            "  bond-engine price      --bonds FILE [--calendars FILE] [--market FILE] [--out FILE] [--threads N] [--strict]",
            "  bond-engine elasticity --demand FILE [--out FILE]",
            "  bond-engine version");

    private Main() {
    }

    public static void main(String[] args) {
        int code = run(List.of(args), System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    /** Testable entry point: no System.exit, explicit streams. */
    static int run(List<String> args, PrintStream out, PrintStream err) {
        String command = args.isEmpty() ? "version" : args.get(0);
        Map<String, String> opts;
        try {
            opts = options(args.subList(Math.min(1, args.size()), args.size()));
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.println(USAGE);
            return EXIT_USAGE;
        }
        try {
            return switch (command) {
                case "version" -> {
                    out.println("{\"engine\":\"" + ENGINE_NAME + "\",\"version\":\"" + ENGINE_VERSION + "\"}");
                    yield EXIT_OK;
                }
                case "run" -> runData(opts, out, err);
                case "price" -> {
                    allow(opts, "bonds", "calendars", "market", "out", "threads", "strict");
                    yield price(path(opts, "bonds", true), path(opts, "calendars", false),
                            path(opts, "market", false), null, opts, out, err);
                }
                case "elasticity" -> {
                    allow(opts, "demand", "out");
                    yield price(null, null, null, path(opts, "demand", true), opts, out, err);
                }
                default -> throw new IllegalArgumentException("Unknown command: " + command);
            };
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.println(USAGE);
            return EXIT_USAGE;
        } catch (InputFormatException e) {
            err.println("input error: " + e.getMessage());
            return EXIT_INPUT;
        }
    }

    private static int runData(Map<String, String> opts, PrintStream out, PrintStream err) {
        allow(opts, "data", "out", "threads", "strict");
        Path dir = path(opts, "data", true);
        if (!Files.isDirectory(dir)) {
            throw new InputFormatException(dir + " is not a directory");
        }
        Path bonds = dir.resolve("bonds.csv");
        if (!Files.exists(bonds)) {
            bonds = dir.resolve("bonds.json");
        }
        if (!Files.exists(bonds)) {
            throw new InputFormatException(dir + " has neither bonds.csv nor bonds.json");
        }
        return price(bonds, existing(dir.resolve("calendars.json")), existing(dir.resolve("market.json")),
                existing(dir.resolve("demand.csv")), opts, out, err);
    }

    /** Runs whichever sections have inputs and writes one report. */
    private static int price(Path bondsPath, Path calendarsPath, Path marketPath, Path demandPath,
                             Map<String, String> opts, PrintStream out, PrintStream err) {
        int threads = threads(opts);
        List<ReportWriter.InputRef> inputs = new ArrayList<>();

        Map<String, HolidayCalendar> calendars = CalendarReader.builtIn();
        if (calendarsPath != null) {
            InputFile f = InputFile.read(calendarsPath);
            inputs.add(new ReportWriter.InputRef("calendars", f));
            calendars = CalendarReader.read(f);
        }

        ReportWriter.CurveSection curveSection = null;
        if (bondsPath != null) {
            if (marketPath == null) {
                curveSection = new ReportWriter.CurveSection(null, null, "no market data supplied");
            } else {
                InputFile f = InputFile.read(marketPath);
                inputs.add(new ReportWriter.InputRef("market_data", f));
                curveSection = curve(MarketDataReader.read(f), calendars);
            }
        }

        List<BondResult> results = null;
        if (bondsPath != null) {
            InputFile f = InputFile.read(bondsPath);
            inputs.add(new ReportWriter.InputRef("term_sheets", f));
            List<BondRecord> records = BondRecordParser.parse(TermSheetReader.read(f), calendars,
                    curveSection.snapshot() == null ? null : curveSection.snapshot().referenceDate());
            results = BatchEngine.priceAll(records,
                    curveSection.result() == null ? null : curveSection.result().curve(),
                    curveSection.unavailableReason(), threads);
        }

        ReportWriter.ElasticitySection elasticity = null;
        if (demandPath != null) {
            InputFile f = InputFile.read(demandPath);
            inputs.add(new ReportWriter.InputRef("demand", f));
            elasticity = elasticity(DemandReader.read(f));
        }

        String json = ReportWriter.toJson(new ReportWriter.Report(ENGINE_NAME, ENGINE_VERSION, inputs,
                curveSection, results, elasticity));
        write(opts.get("out"), json, out);

        int failed = 0;
        if (results != null) {
            for (BondResult r : results) {
                if (r instanceof BondResult.Failed) {
                    failed++;
                }
            }
            err.println("priced " + (results.size() - failed) + " of " + results.size() + " records; "
                    + failed + " failed (see bonds[].error)");
        }
        if (curveSection != null && curveSection.result() == null) {
            err.println("curve unavailable: " + curveSection.unavailableReason());
        }
        if (elasticity != null) {
            err.println(elasticity.result() == null ? "elasticity rejected: " + elasticity.rejectedReason()
                    : "elasticity estimated from " + elasticity.result().sampleSize() + " observations");
        }
        return failed > 0 && opts.containsKey("strict") ? EXIT_RECORD_FAILURES : EXIT_OK;
    }

    private static ReportWriter.CurveSection curve(MarketDataReader.Snapshot s, Map<String, HolidayCalendar> calendars) {
        if (s.instrumentError() != null) {
            return new ReportWriter.CurveSection(s, null, "market data: " + s.instrumentError());
        }
        HolidayCalendar cal = calendars.get(s.calendar());
        if (cal == null) {
            return new ReportWriter.CurveSection(s, null, "market data calendar '" + s.calendar() + "' is not defined");
        }
        try {
            return new ReportWriter.CurveSection(s, CurveBootstrapper.bootstrap(s.referenceDate(), s.instruments(), cal), null);
        } catch (RuntimeException e) {
            return new ReportWriter.CurveSection(s, null, "bootstrap failed: " + e.getMessage());
        }
    }

    private static ReportWriter.ElasticitySection elasticity(DemandReader.Demand d) {
        try {
            return new ReportWriter.ElasticitySection(d, ElasticityEstimator.estimate(d.observations()), null);
        } catch (IllegalArgumentException e) {
            return new ReportWriter.ElasticitySection(d, null, e.getMessage());
        }
    }

    private static void write(String outPath, String json, PrintStream out) {
        if (outPath == null) {
            out.print(json);
            out.flush();
            return;
        }
        try {
            Files.writeString(Path.of(outPath), json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new InputFormatException("cannot write " + outPath + ": " + e.getMessage(), e);
        }
    }

    // ---- option parsing -------------------------------------------------------------------------

    private static final Set<String> FLAGS = Set.of("strict");

    static Map<String, String> options(List<String> args) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            if (!a.startsWith("--") || a.length() == 2) {
                throw new IllegalArgumentException("unexpected argument '" + a + "'");
            }
            String key = a.substring(2);
            String value;
            if (FLAGS.contains(key)) {
                value = "true";
            } else if (i + 1 < args.size()) {
                value = args.get(++i);
            } else {
                throw new IllegalArgumentException("option --" + key + " needs a value");
            }
            if (m.put(key, value) != null) {
                throw new IllegalArgumentException("option --" + key + " given twice");
            }
        }
        return m;
    }

    private static void allow(Map<String, String> opts, String... allowed) {
        List<String> ok = List.of(allowed);
        for (String k : opts.keySet()) {
            if (!ok.contains(k)) {
                throw new IllegalArgumentException("unknown option --" + k);
            }
        }
    }

    private static Path path(Map<String, String> opts, String key, boolean required) {
        String v = opts.get(key);
        if (v == null) {
            if (required) {
                throw new IllegalArgumentException("missing required option --" + key);
            }
            return null;
        }
        return Path.of(v);
    }

    private static Path existing(Path p) {
        return Files.exists(p) ? p : null;
    }

    private static int threads(Map<String, String> opts) {
        String v = opts.get("threads");
        if (v == null) {
            return Runtime.getRuntime().availableProcessors();
        }
        try {
            int t = Integer.parseInt(v);
            if (t < 1 || t > 1024) {
                throw new NumberFormatException();
            }
            return t;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--threads must be an integer in [1, 1024]; got '" + v + "'", e);
        }
    }
}
