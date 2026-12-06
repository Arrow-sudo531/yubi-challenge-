package com.yubi.bond.io;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.yubi.bond.curve.CurveBootstrapper;
import com.yubi.bond.elasticity.ElasticityEstimator;
import com.yubi.bond.engine.BondResult;
import com.yubi.bond.engine.ErrorCode;
import com.yubi.bond.pricing.CashFlow;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Writes the run report as JSON, deterministically.
 *
 * <ul>
 *   <li>Fixed field order (written by hand, not by reflection); bonds in input order.</li>
 *   <li>Doubles are written with {@link Double#toString}: the shortest decimal that round-trips to the
 *       same double, so output is exact and identical on every JVM 19+.</li>
 *   <li>Two-space indent and {@code \n} line ends on every platform.</li>
 *   <li>No timestamps, host names, absolute paths or thread counts. Inputs are identified by file name
 *       and SHA-256, so the same inputs give byte-identical output.</li>
 * </ul>
 */
public final class ReportWriter {

    /** A named input, its hash, and any warnings from reading it (such as ignored columns). */
    public record InputRef(String role, InputFile file, List<String> warnings) {
        public InputRef {
            warnings = List.copyOf(warnings);
        }

        public InputRef(String role, InputFile file) {
            this(role, file, List.of());
        }
    }

    /** Curve section: a bootstrap result, or the reason there is no curve. */
    public record CurveSection(MarketDataReader.Snapshot snapshot, CurveBootstrapper.Result result, String unavailableReason) {
    }

    /** Elasticity section: observations read, the estimate, or the reason it was rejected. */
    public record ElasticitySection(DemandReader.Demand demand, ElasticityEstimator.Result result, String rejectedReason) {
    }

    /** Everything that goes into one report. Sections may be null when not requested. */
    public record Report(String engine, String version, List<InputRef> inputs, CurveSection curve,
                         List<BondResult> bonds, ElasticitySection elasticity) {
    }

    /** Conventions the numbers depend on, stated in the output itself. */
    static final String[][] CONVENTIONS = {
        {"units", "prices, accrued, cash flows and DV01 per 100 original face; rates, yields and spreads as decimals"},
        {"clean_dirty", "dirty = clean + accrued; accrued = outstanding face (100 unless amortizing) * coupon * dayCount(accrual start, settlement); no ex-coupon period"},
        {"yield", "street/ICMA yield compounded at coupon frequency f: dirty = sum CF_i (1 + y/f)^(-t_i), t_i = f * ACT/ACT ICMA(settlement, accrual end_i)"},
        {"risk", "Macaulay and modified duration in years, convexity in years^2, DV01 = -dP/dy * 0.0001 (analytic, at the yield)"},
        {"amortization", "principal repaid on coupon dates per 100 original face; coupons accrue on the face outstanding at period start; prices are per 100 original face"},
        {"calls_puts", "workout analysis, no option model: yield to each call/put date reproduces the dirty price; yield to worst = min(yield to maturity, yields to call); puts are reported but are the holder's option"},
        {"settlement", "settlement_date from the record, else the market reference_date; no settlement lag added"},
        {"curve", "bootstrapped from deposits and par bonds; log-linear discount factors; time ACT/365F from reference date; flat-forward extrapolation beyond the last node, flagged per bond"},
        {"curve_price", "dirty = sum CF_i DF(payment date_i) / DF(settlement)"},
        {"z_spread", "constant added to continuously compounded zero rates so the curve price equals the quoted dirty price"},
        {"elasticity", "OLS of ln(quantity) on ln(price); 95% CI uses Student t with n-2 degrees of freedom"},
    };

    private ReportWriter() {
    }

    public static String toJson(Report report) {
        StringWriter sw = new StringWriter();
        write(report, sw);
        return sw.toString();
    }

    /** Streams the report to {@code out} (not closed). Same bytes as {@link #toJson}. */
    public static void write(Report report, java.io.Writer out) {
        // ASCII-only output (non-ASCII written as JSON escapes): bytes do not depend on console or file charset.
        JsonFactory factory = JsonFactory.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build();
        try {
            JsonGenerator g = factory.createGenerator(out);
            DefaultIndenter indenter = new DefaultIndenter("  ", "\n");
            g.setPrettyPrinter(new DefaultPrettyPrinter()
                    .withObjectIndenter(indenter).withArrayIndenter(indenter));
            write(g, report);
            g.flush();
            out.write('\n');
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(JsonGenerator g, Report r) throws IOException {
        g.writeStartObject();
        g.writeObjectFieldStart("engine");
        g.writeStringField("name", r.engine());
        g.writeStringField("version", r.version());
        g.writeEndObject();

        g.writeArrayFieldStart("inputs");
        for (InputRef in : r.inputs()) {
            g.writeStartObject();
            g.writeStringField("role", in.role());
            g.writeStringField("file", in.file().name());
            g.writeStringField("sha256", in.file().sha256());
            if (!in.warnings().isEmpty()) {
                g.writeArrayFieldStart("warnings");
                for (String w : in.warnings()) {
                    g.writeString(w);
                }
                g.writeEndArray();
            }
            g.writeEndObject();
        }
        g.writeEndArray();

        g.writeObjectFieldStart("conventions");
        for (String[] c : CONVENTIONS) {
            g.writeStringField(c[0], c[1]);
        }
        g.writeEndObject();

        if (r.curve() != null) {
            writeCurve(g, r.curve());
        }
        if (r.bonds() != null) {
            writeSummary(g, r.bonds());
            g.writeArrayFieldStart("bonds");
            for (BondResult b : r.bonds()) {
                writeBond(g, b);
            }
            g.writeEndArray();
        }
        if (r.elasticity() != null) {
            writeElasticity(g, r.elasticity());
        }
        g.writeEndObject();
    }

    private static void writeCurve(JsonGenerator g, CurveSection c) throws IOException {
        g.writeObjectFieldStart("market_data");
        MarketDataReader.Snapshot s = c.snapshot();
        if (s != null) {
            g.writeStringField("snapshot_id", s.snapshotId());
            g.writeStringField("label", s.label());
            g.writeStringField("reference_date", s.referenceDate().toString());
            g.writeStringField("calendar", s.calendar());
        }
        g.writeObjectFieldStart("curve");
        if (c.result() == null) {
            g.writeStringField("status", "UNAVAILABLE");
            g.writeStringField("reason", c.unavailableReason());
        } else {
            g.writeStringField("status", "AVAILABLE");
            g.writeNumberField("max_abs_repricing_error", c.result().maxAbsRepricingError());
            g.writeArrayFieldStart("nodes");
            for (CurveBootstrapper.Node n : c.result().nodes()) {
                g.writeStartObject();
                g.writeStringField("instrument", n.instrumentId());
                g.writeStringField("type", n.type());
                g.writeStringField("node_date", n.nodeDate().toString());
                g.writeNumberField("discount_factor", n.discountFactor());
                g.writeNumberField("zero_rate_cc", n.zeroRate());
                g.writeNumberField("repricing_error", n.repricingError());
                g.writeEndObject();
            }
            g.writeEndArray();
        }
        g.writeEndObject();
        g.writeEndObject();
    }

    private static void writeSummary(JsonGenerator g, List<BondResult> bonds) throws IOException {
        Map<ErrorCode, Integer> byCode = new EnumMap<>(ErrorCode.class);
        int priced = 0;
        for (BondResult b : bonds) {
            if (b instanceof BondResult.Failed f) {
                byCode.merge(f.code(), 1, Integer::sum);
            } else {
                priced++;
            }
        }
        g.writeObjectFieldStart("summary");
        g.writeNumberField("records", bonds.size());
        g.writeNumberField("priced", priced);
        g.writeNumberField("failed", bonds.size() - priced);
        g.writeObjectFieldStart("failed_by_code");
        for (Map.Entry<ErrorCode, Integer> e : byCode.entrySet()) {
            g.writeNumberField(e.getKey().name(), e.getValue());
        }
        g.writeEndObject();
        g.writeEndObject();
    }

    private static void writeBond(JsonGenerator g, BondResult b) throws IOException {
        g.writeStartObject();
        g.writeNumberField("index", b.index());
        g.writeStringField("id", b.id());
        switch (b) {
            case BondResult.Failed f -> {
                g.writeNumberField("line", f.line());
                g.writeStringField("status", "FAILED");
                g.writeObjectFieldStart("error");
                g.writeStringField("code", f.code().name());
                g.writeStringField("message", f.message());
                g.writeEndObject();
            }
            case BondResult.Priced p -> {
                g.writeNumberField("line", p.line());
                g.writeStringField("status", "PRICED");
                g.writeStringField("settlement_date", p.settlement().toString());
                g.writeObjectFieldStart("quote");
                g.writeStringField("type", p.quote().type().name());
                g.writeNumberField("value", p.quote().value());
                g.writeEndObject();
                g.writeNumberField("yield", p.yield());
                g.writeNumberField("solver_iterations", p.solverIterations());
                g.writeNumberField("accrued", p.accrued());
                g.writeNumberField("clean_price", p.clean());
                g.writeNumberField("dirty_price", p.dirty());
                g.writeObjectFieldStart("risk");
                g.writeNumberField("macaulay_duration", p.risk().macaulayDuration());
                g.writeNumberField("modified_duration", p.risk().modifiedDuration());
                g.writeNumberField("convexity", p.risk().convexity());
                g.writeNumberField("dv01", p.risk().dv01());
                g.writeEndObject();
                g.writeObjectFieldStart("curve");
                switch (p.curve()) {
                    case BondResult.CurveMeasures.Available a -> {
                        g.writeStringField("status", "AVAILABLE");
                        g.writeNumberField("curve_dirty_price", a.curveDirty());
                        g.writeNumberField("z_spread_cc", a.zSpread());
                        g.writeBooleanField("uses_extrapolation", a.usesExtrapolation());
                    }
                    case BondResult.CurveMeasures.Unavailable u -> {
                        g.writeStringField("status", "UNAVAILABLE");
                        g.writeStringField("reason", u.reason());
                    }
                }
                g.writeEndObject();
                g.writeArrayFieldStart("cash_flows");
                for (CashFlow cf : p.cashFlows()) {
                    g.writeStartObject();
                    g.writeStringField("type", cf.type().name());
                    g.writeStringField("accrual_start", cf.accrualStart().toString());
                    g.writeStringField("accrual_end", cf.accrualEnd().toString());
                    g.writeStringField("payment_date", cf.paymentDate().toString());
                    g.writeNumberField("accrual_fraction", cf.accrualFraction());
                    g.writeNumberField("amount", cf.amount());
                    g.writeNumberField("periods_to_flow", cf.periods());
                    g.writeEndObject();
                }
                g.writeEndArray();
                if (p.workouts() != null) {
                    writeWorkouts(g, p.workouts());
                }
            }
        }
        g.writeEndObject();
    }

    private static void writeWorkouts(JsonGenerator g, BondResult.Workouts w) throws IOException {
        g.writeObjectFieldStart("workouts");
        g.writeNumberField("yield_to_worst", w.yieldToWorst());
        g.writeNumberField("clean_price_to_worst", w.priceToWorst());
        g.writeStringField("worst", w.worst());
        g.writeNumberField("expired_exercise_dates", w.expired());
        g.writeArrayFieldStart("scenarios");
        for (BondResult.Workout s : w.items()) {
            g.writeStartObject();
            g.writeStringField("type", s.type());
            g.writeStringField("date", s.date().toString());
            g.writeNumberField("exercise_price", s.exercisePrice());
            if (s.error() == null) {
                g.writeNumberField("yield", s.yield());
            } else {
                g.writeNullField("yield");
                g.writeStringField("error", s.error());
            }
            g.writeNumberField("clean_price_at_ytm", s.cleanPrice());
            g.writeEndObject();
        }
        g.writeEndArray();
        g.writeEndObject();
    }

    private static void writeElasticity(JsonGenerator g, ElasticitySection e) throws IOException {
        g.writeObjectFieldStart("elasticity");
        g.writeArrayFieldStart("data_notes");
        for (String n : e.demand().notes()) {
            g.writeString(n);
        }
        g.writeEndArray();
        g.writeNumberField("rows_used", e.demand().observations().size());
        g.writeArrayFieldStart("rows_rejected");
        for (DemandReader.RowError re : e.demand().rejected()) {
            g.writeStartObject();
            g.writeNumberField("line", re.line());
            g.writeStringField("message", re.message());
            g.writeEndObject();
        }
        g.writeEndArray();
        if (e.result() == null) {
            g.writeStringField("status", "REJECTED");
            g.writeStringField("reason", e.rejectedReason());
        } else {
            ElasticityEstimator.Result r = e.result();
            g.writeStringField("status", "ESTIMATED");
            g.writeNumberField("estimate", r.elasticity());
            g.writeNumberField("standard_error", r.standardError());
            g.writeNumberField("ci95_lower", r.ciLower());
            g.writeNumberField("ci95_upper", r.ciUpper());
            g.writeNumberField("n", r.sampleSize());
            g.writeNumberField("intercept", r.intercept());
            g.writeNumberField("r_squared", r.rSquared());
            g.writeNumberField("t_critical", r.tCritical());
            g.writeStringField("caveat", r.caveat());
        }
        g.writeEndObject();
    }
}
