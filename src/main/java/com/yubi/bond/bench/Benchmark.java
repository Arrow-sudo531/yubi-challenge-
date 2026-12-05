package com.yubi.bond.bench;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.curve.DiscountCurve;
import com.yubi.bond.engine.BatchEngine;
import com.yubi.bond.engine.BondRecord;
import com.yubi.bond.engine.BondResult;
import com.yubi.bond.io.ReportWriter;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Measures, and only reports what it measured:
 * <ul>
 *   <li><b>Latency</b>: wall time of one {@link BatchEngine#priceOne} call (settle, yield solve, risk,
 *       curve price and Z-spread), single thread, every bond of the portfolio, after warm-up.
 *       Reported as p50/p95/p99/max in microseconds.</li>
 *   <li><b>Throughput and speedup</b>: wall time of {@link BatchEngine#priceAll} for each portfolio size
 *       and thread count; median of {@code reps} runs after warm-up. Speedup = T(1 thread) / T(n threads).</li>
 *   <li><b>Determinism</b>: SHA-256 of the full JSON report for every configuration; all must match per size.</li>
 * </ul>
 * Output is a JSON-ish text report; unlike pricing output it contains timings, so it is not reproducible.
 */
public final class Benchmark {

    public record Config(List<Integer> sizes, List<Integer> threads, int reps, long seed) {
    }

    private Benchmark() {
    }

    public static String run(Config cfg, LocalDate settlement, HolidayCalendar calendar, DiscountCurve curve,
                             String snapshotId) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"note\": \"SYNTHETIC portfolio (seed ").append(cfg.seed())
                .append("); timings are measurements on the environment below, not guarantees\",\n");
        environment(sb, snapshotId);

        // Warm-up: JIT-compile the whole pricing path before measuring anything.
        List<BondRecord> warm = SyntheticPortfolio.generate(2000, cfg.seed() + 1, settlement, calendar);
        long warmStart = System.nanoTime();
        while (System.nanoTime() - warmStart < 3_000_000_000L) {
            BatchEngine.priceAll(warm, curve, null, 1);
        }

        int base = cfg.sizes().get(0);
        List<BondRecord> latencyPortfolio = SyntheticPortfolio.generate(base, cfg.seed(), settlement, calendar);
        long[] ns = new long[latencyPortfolio.size()];
        int failed = 0;
        for (int i = 0; i < ns.length; i++) {
            long t0 = System.nanoTime();
            BondResult r = BatchEngine.priceOne(latencyPortfolio.get(i), curve, null);
            ns[i] = System.nanoTime() - t0;
            failed += r instanceof BondResult.Failed ? 1 : 0;
        }
        Arrays.sort(ns);
        sb.append("  \"latency_single_thread_us\": {\"bonds\": ").append(ns.length)
                .append(", \"failed\": ").append(failed)
                .append(", \"p50\": ").append(us(pct(ns, 50)))
                .append(", \"p95\": ").append(us(pct(ns, 95)))
                .append(", \"p99\": ").append(us(pct(ns, 99)))
                .append(", \"max\": ").append(us(ns[ns.length - 1]))
                .append(", \"mean\": ").append(us(Arrays.stream(ns).sum() / ns.length)).append("},\n");

        sb.append("  \"batch\": [\n");
        List<String> rows = new ArrayList<>();
        for (int size : cfg.sizes()) {
            List<BondRecord> portfolio = SyntheticPortfolio.generate(size, cfg.seed(), settlement, calendar);
            double oneThread = Double.NaN;
            String referenceHash = null;
            for (int t : cfg.threads()) {
                long[] wall = new long[cfg.reps()];
                List<BondResult> last = null;
                for (int r = 0; r < cfg.reps(); r++) {
                    long t0 = System.nanoTime();
                    last = BatchEngine.priceAll(portfolio, curve, null, t);
                    wall[r] = System.nanoTime() - t0;
                }
                Arrays.sort(wall);
                double medianMs = wall[wall.length / 2] / 1e6;
                if (t == cfg.threads().get(0)) {
                    oneThread = medianMs;
                }
                String hash = sha256(new ReportWriter.Report("bench", "0", List.of(), null, last, null));
                if (referenceHash == null) {
                    referenceHash = hash;
                }
                rows.add(String.format(java.util.Locale.ROOT,
                        "    {\"bonds\": %d, \"threads\": %d, \"median_ms\": %.1f, \"min_ms\": %.1f, \"max_ms\": %.1f, "
                                + "\"bonds_per_sec\": %.0f, \"speedup_vs_%d_thread\": %.2f, \"output_identical\": %b}",
                        size, t, medianMs, wall[0] / 1e6, wall[wall.length - 1] / 1e6, size / (medianMs / 1e3),
                        cfg.threads().get(0), oneThread / medianMs, hash.equals(referenceHash)));
            }
        }
        sb.append(String.join(",\n", rows)).append("\n  ]\n}\n");
        return sb.toString();
    }

    private static void environment(StringBuilder sb, String snapshotId) {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("java", System.getProperty("java.vm.vendor") + " " + System.getProperty("java.vm.name") + " "
                + System.getProperty("java.runtime.version"));
        env.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version") + " "
                + System.getProperty("os.arch"));
        env.put("cpu", cpuModel());
        env.put("available_processors", String.valueOf(Runtime.getRuntime().availableProcessors()));
        env.put("max_heap_mb", String.valueOf(Runtime.getRuntime().maxMemory() / (1024 * 1024)));
        env.put("jvm_args", String.join(" ", ManagementFactory.getRuntimeMXBean().getInputArguments()));
        env.put("gc", String.join(",", new TreeSet<>(ManagementFactory.getGarbageCollectorMXBeans().stream()
                .map(java.lang.management.GarbageCollectorMXBean::getName).toList())));
        env.put("market_snapshot", snapshotId);
        sb.append("  \"environment\": {");
        List<String> kv = new ArrayList<>();
        env.forEach((k, v) -> kv.add("\"" + k + "\": \"" + v.replace("\\", "\\\\").replace("\"", "'") + "\""));
        sb.append(String.join(", ", kv)).append("},\n");
    }

    private static String cpuModel() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/cpuinfo"), StandardCharsets.UTF_8)) {
                if (line.startsWith("model name")) {
                    return line.substring(line.indexOf(':') + 1).trim();
                }
            }
        } catch (Exception e) {
            // not Linux, or not readable
        }
        String id = System.getenv("PROCESSOR_IDENTIFIER");
        return id == null ? "unknown" : id;
    }

    static long pct(long[] sorted, int p) {
        int idx = (int) Math.ceil(p / 100.0 * sorted.length) - 1; // nearest-rank
        return sorted[Math.max(0, Math.min(sorted.length - 1, idx))];
    }

    private static String us(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.1f", nanos / 1e3);
    }

    /** SHA-256 of the full JSON report, streamed so large portfolios need no giant string. */
    private static String sha256(ReportWriter.Report report) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (java.io.Writer w = new java.io.OutputStreamWriter(new java.security.DigestOutputStream(
                    java.io.OutputStream.nullOutputStream(), md), StandardCharsets.UTF_8)) {
                ReportWriter.write(report, w);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException | java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
