package com.yubi.bond.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {

    static final Path DATA = Path.of(System.getProperty("project.basedir", ".")).resolve("data");

    record Run(int code, String out, String err) {
    }

    static Run run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(List.of(args), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void versionCommandPrintsJsonAndSucceeds() {
        Run r = run("version");
        assertEquals(0, r.code());
        assertEquals("{\"engine\":\"yubi-bond-engine\",\"version\":\"1.0.0\"}", r.out().strip());
    }

    @Test
    void usageErrorsExitWith2() {
        assertEquals(2, run("nope").code());
        assertTrue(run("nope").err().contains("Unknown command"));
        assertEquals(2, run("price").code());
        assertEquals(2, run("price", "--bonds").code());
        assertEquals(2, run("price", "--bonds", "x", "--bogus", "1").code());
        assertEquals(2, run("price", "--bonds", "x", "--bonds", "y").code());
        assertEquals(2, run("run", "--data", DATA.toString(), "--threads", "0").code());
        assertEquals(2, run("bench").code());
        assertEquals(2, run("bench", "--data", DATA.toString(), "--sizes", "0").code());
    }

    @Test
    void unusableInputFileExitsWith3() {
        Run r = run("price", "--bonds", DATA.resolve("does-not-exist.csv").toString());
        assertEquals(3, r.code());
        assertTrue(r.err().contains("does-not-exist.csv"), r.err());
    }

    @Test
    void sampleRunPricesGoodRecordsAndReportsEveryBadOne() throws IOException {
        Run r = run("run", "--data", DATA.toString(), "--threads", "4");
        assertEquals(0, r.code(), r.err());
        JsonNode root = new ObjectMapper().readTree(r.out());

        JsonNode summary = root.get("summary");
        assertEquals(33, summary.get("records").asInt());
        assertEquals(20, summary.get("priced").asInt());
        Map<String, Integer> byCode = new TreeMap<>();
        summary.get("failed_by_code").properties().forEach(e -> byCode.put(e.getKey(), e.getValue().asInt()));
        assertEquals(Map.of("PARSE_ERROR", 5, "DUPLICATE_ID", 1, "UNKNOWN_CALENDAR", 1, "INVALID_TERMS", 3,
                "PRICING_ERROR", 2, "SOLVER_ERROR", 1), byCode);

        JsonNode curve = root.get("market_data").get("curve");
        assertEquals("AVAILABLE", curve.get("status").asText());
        assertTrue(curve.get("max_abs_repricing_error").asDouble() < 1e-10);

        List<String> ids = new ArrayList<>();
        for (JsonNode b : root.get("bonds")) {
            ids.add(b.get("id").asText());
            if (b.get("id").asText().equals("PAR-ON-COUPON")) {
                // Coupon date, coupon = yield: par exactly (up to rounding), accrued zero.
                assertEquals(0.0, b.get("accrued").asDouble());
                assertEquals(100.0, b.get("clean_price").asDouble(), 1e-12);
            }
            if (b.get("id").asText().equals("CALLABLE-PREMIUM")) {
                // premium bond callable soon at 102: the near call is the worst case
                JsonNode w = b.get("workouts");
                assertEquals("CALL 2027-03-15", w.get("worst").asText());
                assertTrue(w.get("yield_to_worst").asDouble() < b.get("yield").asDouble());
            }
            if (b.get("id").asText().equals("AMORT-SINKER")) {
                long amort = 0;
                for (JsonNode cf : b.get("cash_flows")) {
                    amort += cf.get("type").asText().equals("AMORTIZATION") ? 1 : 0;
                }
                assertEquals(4, amort);
            }
            if (b.get("id").asText().equals("LONG-40Y")) {
                assertTrue(b.get("curve").get("uses_extrapolation").asBoolean());
            }
        }
        assertEquals("GSEC-2031-SA", ids.get(0));
        assertEquals("QUOTED,ID", ids.get(16));

        JsonNode el = root.get("elasticity");
        assertEquals("ESTIMATED", el.get("status").asText());
        assertEquals(40, el.get("n").asInt());
        assertEquals(1, el.get("rows_rejected").size());
        assertTrue(el.get("data_notes").get(0).asText().startsWith("SYNTHETIC"));
    }

    @Test
    void outputIsIdenticalAcrossThreadCountsAndRuns() {
        String one = run("run", "--data", DATA.toString(), "--threads", "1").out();
        for (String t : List.of("2", "7", "16")) {
            assertEquals(one, run("run", "--data", DATA.toString(), "--threads", t).out(), "threads=" + t);
        }
        assertTrue(one.endsWith("}\n") && !one.contains("\r"));
        assertTrue(one.chars().allMatch(c -> c < 128), "output must be ASCII");
    }

    @Test
    void strictModeAndOutFile(@TempDir Path tmp) throws IOException {
        Path outFile = tmp.resolve("report.json");
        Run r = run("run", "--data", DATA.toString(), "--out", outFile.toString(), "--strict");
        assertEquals(1, r.code());
        assertEquals("", r.out());
        assertEquals(run("run", "--data", DATA.toString()).out(), Files.readString(outFile));
    }

    @Test
    void jsonTermSheetsAndBrokenMarketDataStillPrice(@TempDir Path tmp) throws IOException {
        Path market = tmp.resolve("market.json");
        Files.writeString(market, "{\"snapshot_id\": \"S\", \"reference_date\": \"2026-12-04\", \"calendar\": \"NOPE\","
                + " \"instruments\": []}");
        Run r = run("price", "--bonds", DATA.resolve("bonds_sample.json").toString(),
                "--calendars", DATA.resolve("calendars.json").toString(), "--market", market.toString());
        assertEquals(0, r.code(), r.err());
        JsonNode root = new ObjectMapper().readTree(r.out());
        assertEquals("UNAVAILABLE", root.get("market_data").get("curve").get("status").asText());
        assertEquals(2, root.get("summary").get("priced").asInt());
        JsonNode first = root.get("bonds").get(0);
        assertEquals("UNAVAILABLE", first.get("curve").get("status").asText());
        assertTrue(first.get("curve").get("reason").asText().contains("NOPE"));
        assertTrue(root.get("bonds").get(2).get("error").get("message").asText().contains("stub_tpye"));
    }

    @Test
    void elasticityCommandRejectsConstantPrices(@TempDir Path tmp) throws IOException {
        Path demand = tmp.resolve("d.csv");
        Files.writeString(demand, "price,quantity\n100,5\n100,6\n100,7\n");
        Run r = run("elasticity", "--demand", demand.toString());
        assertEquals(0, r.code(), r.err());
        JsonNode el = new ObjectMapper().readTree(r.out()).get("elasticity");
        assertEquals("REJECTED", el.get("status").asText());
        assertTrue(r.err().contains("elasticity rejected"));
    }
}
