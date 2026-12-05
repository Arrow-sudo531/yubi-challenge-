package com.yubi.bond.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.curve.CurveBootstrapper;
import com.yubi.bond.curve.CurveInstrument;
import com.yubi.bond.curve.DiscountCurve;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.io.ReportWriter;
import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Sequential and parallel batch pricing must give byte-identical output, in input order, and a bad
 * record must not disturb its neighbours.
 */
class BatchDeterminismTest {

    static final long SEED = 20261206L;
    static final LocalDate REF = LocalDate.of(2026, 12, 4);

    static DiscountCurve curve() {
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();
        List<CurveInstrument> ins = List.of(
                new CurveInstrument.Deposit("D3M", REF.plusMonths(3), 0.06, DayCount.ACT_360),
                new CurveInstrument.ParBond("B2", REF.plusYears(2), 0.065, Frequency.SEMI_ANNUAL,
                        DayCount.THIRTY_360_BOND_BASIS, BusinessDayConvention.FOLLOWING),
                new CurveInstrument.ParBond("B10", REF.plusYears(10), 0.07, Frequency.SEMI_ANNUAL,
                        DayCount.THIRTY_360_BOND_BASIS, BusinessDayConvention.FOLLOWING));
        return CurveBootstrapper.bootstrap(REF, ins, cal).curve();
    }

    /** Random valid and invalid records; about 1 in 10 is deliberately bad. */
    static List<BondRecord> portfolio(int n, long seed) {
        Random rnd = new Random(seed);
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();
        Frequency[] freqs = Frequency.values();
        DayCount[] dcs = DayCount.values();
        StubType[] stubs = StubType.values();
        List<BondRecord> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String id = "R" + i;
            if (rnd.nextInt(10) == 0) {
                out.add(new BondRecord.Invalid(i, id, i + 2, ErrorCode.PARSE_ERROR, "synthetic bad record " + i));
                continue;
            }
            Frequency f = freqs[rnd.nextInt(freqs.length)];
            LocalDate issue = REF.minusDays(rnd.nextInt(1500));
            LocalDate maturity = REF.plusDays(30 + rnd.nextInt(30 * 365));
            StubType stub = stubs[1 + rnd.nextInt(stubs.length - 1)]; // any irregular term is legal
            double coupon = rnd.nextInt(5) == 0 ? 0.0 : rnd.nextInt(1200) / 10000.0;
            Bond bond;
            try {
                bond = Bond.create(id, coupon, 100.0, dcs[rnd.nextInt(dcs.length)],
                        new ScheduleRule(issue, maturity, f, stub, rnd.nextBoolean(),
                                BusinessDayConvention.values()[rnd.nextInt(4)], rnd.nextBoolean()), cal);
            } catch (IllegalArgumentException e) {
                out.add(new BondRecord.Invalid(i, id, i + 2, ErrorCode.INVALID_TERMS, e.getMessage()));
                continue;
            }
            Quote q = switch (rnd.nextInt(4)) {
                case 0 -> new Quote(Quote.Type.YIELD, -0.01 + 0.13 * rnd.nextDouble());
                case 1 -> new Quote(Quote.Type.DIRTY, 60 + 60 * rnd.nextDouble());
                case 2 -> new Quote(Quote.Type.CLEAN, 60 + 60 * rnd.nextDouble());
                default -> new Quote(Quote.Type.YIELD, -3.0); // 1 + y/f <= 0: per-record PRICING_ERROR
            };
            out.add(new BondRecord.Valid(i, id, i + 2, bond, REF, q));
        }
        return List.copyOf(out);
    }

    static String report(List<BondResult> results) {
        return ReportWriter.toJson(new ReportWriter.Report("t", "0", List.of(), null, results, null));
    }

    @Test
    void sequentialAndParallelOutputAreByteIdentical() {
        System.out.println("BatchDeterminismTest seed=" + SEED);
        List<BondRecord> records = portfolio(3000, SEED);
        DiscountCurve curve = curve();
        String sequential = report(BatchEngine.priceAll(records, curve, null, 1));
        for (int threads : new int[] {2, 3, 8, 32}) {
            assertEquals(sequential, report(BatchEngine.priceAll(records, curve, null, threads)),
                    "threads=" + threads);
        }
        assertEquals(sequential, report(BatchEngine.priceAll(records, curve, null, 1)), "repeat run");
    }

    @Test
    void resultsKeepInputOrderAndCoverEveryOutcome() {
        List<BondRecord> records = portfolio(3000, SEED);
        List<BondResult> results = BatchEngine.priceAll(records, curve(), null, 8);
        assertEquals(records.size(), results.size());
        java.util.EnumSet<ErrorCode> seen = java.util.EnumSet.noneOf(ErrorCode.class);
        int priced = 0;
        for (int i = 0; i < results.size(); i++) {
            assertEquals(i, results.get(i).index());
            assertEquals(records.get(i).id(), results.get(i).id());
            if (results.get(i) instanceof BondResult.Failed f) {
                seen.add(f.code());
                assertTrue(f.code() != ErrorCode.INTERNAL_ERROR, f.message());
            } else {
                priced++;
            }
        }
        assertTrue(seen.containsAll(List.of(ErrorCode.PARSE_ERROR, ErrorCode.PRICING_ERROR)), seen.toString());
        assertTrue(priced > 2000, "priced " + priced);
    }

    @Test
    void pricedResultsSatisfyTheCoreIdentities() {
        List<BondRecord> records = portfolio(1000, SEED + 1);
        for (BondResult r : BatchEngine.priceAll(records, curve(), null, 4)) {
            if (r instanceof BondResult.Priced p) {
                BondRecord.Valid v = (BondRecord.Valid) records.get(p.index());
                assertEquals(p.dirty(), p.clean() + p.accrued(), 1e-12 * Math.max(1, p.dirty()), p.id());
                double repriced = BondPricer.dirtyPrice(BondPricer.settle(v.bond(), v.settlement()), p.yield());
                assertEquals(repriced, p.dirty(), 0.0, p.id());
                switch (p.quote().type()) {
                    case CLEAN -> assertEquals(p.quote().value(), p.clean(), 1e-9 * p.quote().value(), p.id());
                    case DIRTY -> assertEquals(p.quote().value(), p.dirty(), 1e-9 * p.quote().value(), p.id());
                    case YIELD -> assertEquals(p.quote().value(), p.yield(), 0.0, p.id());
                }
                BondResult.CurveMeasures.Available a = assertInstanceOf(BondResult.CurveMeasures.Available.class,
                        p.curve(), p.id());
                assertTrue(Double.isFinite(a.zSpread()), p.id());
            }
        }
    }

    @Test
    void missingCurveIsReportedPerBondNotSilentlyOmitted() {
        List<BondResult> results = BatchEngine.priceAll(portfolio(50, SEED), null, "no market data supplied", 2);
        for (BondResult r : results) {
            if (r instanceof BondResult.Priced p) {
                assertEquals(new BondResult.CurveMeasures.Unavailable("no market data supplied"), p.curve());
            }
        }
    }
}
