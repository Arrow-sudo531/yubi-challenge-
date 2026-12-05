package com.yubi.bond.curve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.pricing.BondPricer;
import com.yubi.bond.pricing.SettledBond;
import com.yubi.bond.risk.SolverException;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Reference values: QuantLib 1.44, tests/reference/curve_reference.py / .txt. */
class CurveTest {

    static final LocalDate REF = d("2025-01-15");

    static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    /** Same instruments as curve_reference.py. */
    static List<CurveInstrument> referenceInstruments() {
        List<CurveInstrument> list = new ArrayList<>();
        list.add(new CurveInstrument.Deposit("DEP3M", d("2025-04-15"), 0.0400, DayCount.ACT_360));
        list.add(new CurveInstrument.Deposit("DEP6M", d("2025-07-15"), 0.0410, DayCount.ACT_360));
        int[] years = {1, 2, 3, 5, 7, 10};
        double[] coupons = {0.0420, 0.0400, 0.0390, 0.0395, 0.0410, 0.0430};
        for (int i = 0; i < years.length; i++) {
            list.add(new CurveInstrument.ParBond("PAR" + years[i] + "Y", REF.plusYears(years[i]), coupons[i],
                    Frequency.SEMI_ANNUAL, DayCount.THIRTY_360_BOND_BASIS, BusinessDayConvention.UNADJUSTED));
        }
        return list;
    }

    static CurveBootstrapper.Result referenceCurve() {
        return CurveBootstrapper.bootstrap(REF, referenceInstruments(), HolidayCalendar.weekendsOnly());
    }

    static SettledBond offCurveBond() {
        Bond b = Bond.create("B5", 0.05, 100.0, DayCount.ACT_ACT_ICMA, new ScheduleRule(d("2023-06-01"),
                d("2032-06-01"), Frequency.SEMI_ANNUAL, StubType.NONE, false, BusinessDayConvention.UNADJUSTED,
                false), HolidayCalendar.weekendsOnly());
        return BondPricer.settle(b, REF);
    }

    @ParameterizedTest(name = "DF({0})")
    @CsvSource({
        "2025-04-15, 0.990099009900990", "2025-07-15, 0.979802460937181", "2026-01-15, 0.959279283369559",
        "2027-01-15, 0.923908725289888", "2028-01-15, 0.890748791762797", "2030-01-15, 0.822385361485306",
        "2032-01-15, 0.751854191794866", "2035-01-15, 0.650534000420473",
        "2025-02-15, 0.996578530429699", // interpolated
        "2026-07-31, 0.940023903623084", "2031-06-30, 0.770458502059179",
        "2037-01-15, 0.590665761661918", // extrapolated
        "2045-01-15, 0.401553764276443",
    })
    void discountFactorsMatchQuantLib(String date, double qlDf) {
        assertEquals(qlDf, referenceCurve().curve().discountFactor(d(date)), 1e-12);
    }

    @Test
    void curvePriceAndZSpreadMatchQuantLib() {
        DiscountCurve curve = referenceCurve().curve();
        SettledBond sb = offCurveBond();
        assertEquals(106.085170522007, CurvePricer.dirtyPrice(sb, curve), 1e-9);
        assertEquals(0.010895670966, CurvePricer.zSpreadFromClean(sb, curve, 98.5).spread(), 1e-11);
    }

    @Test
    void bootstrappedCurveRepricesItsInputs() {
        CurveBootstrapper.Result r = referenceCurve();
        assertEquals(8, r.nodes().size());
        for (CurveBootstrapper.Node n : r.nodes()) {
            double tol = n.type().equals("DEPOSIT") ? 1e-14 : 1e-10;
            assertEquals(0.0, n.repricingError(), tol, n.toString());
        }
        assertTrue(r.maxAbsRepricingError() <= 1e-10);
        // Deposit closed form: DF = 1 / (1 + 0.04 * 90/360).
        assertEquals(1.0 / 1.01, r.curve().discountFactor(d("2025-04-15")), 1e-16);
    }

    @Test
    void parInputBondHasZeroZSpreadAtPar() {
        CurveBootstrapper.Result r = referenceCurve();
        Bond par5 = Bond.create("PAR5Y", 0.0395, 100.0, DayCount.THIRTY_360_BOND_BASIS, new ScheduleRule(REF,
                REF.plusYears(5), Frequency.SEMI_ANNUAL, StubType.SHORT_FRONT, false, BusinessDayConvention.UNADJUSTED,
                false), HolidayCalendar.weekendsOnly());
        SettledBond sb = BondPricer.settle(par5, REF);
        assertEquals(100.0, CurvePricer.dirtyPrice(sb, r.curve()), 1e-10);
        assertEquals(0.0, CurvePricer.zSpread(sb, r.curve(), 100.0).spread(), 1e-12);
    }

    @Test
    void inputOrderDoesNotChangeTheCurve() {
        List<CurveInstrument> shuffled = new ArrayList<>(referenceInstruments());
        Collections.reverse(shuffled);
        Collections.swap(shuffled, 1, 5);
        DiscountCurve a = referenceCurve().curve();
        DiscountCurve b = CurveBootstrapper.bootstrap(REF, shuffled, HolidayCalendar.weekendsOnly()).curve();
        for (LocalDate date : a.nodeDates()) {
            assertEquals(a.discountFactor(date), b.discountFactor(date), 0.0, "bit-identical at " + date);
        }
    }

    @Test
    void logLinearInterpolationAndFlatForwardExtrapolation() {
        DiscountCurve c = DiscountCurve.of(REF, List.of(d("2026-01-15"), d("2027-01-15")), List.of(0.96, 0.92));
        double t1 = 365 / 365.0;
        double t2 = 730 / 365.0;
        // Exact at nodes; DF(reference) = 1.
        assertEquals(0.96, c.discountFactor(d("2026-01-15")), 1e-16);
        assertEquals(1.0, c.discountFactor(REF));
        // Midway: geometric mean of the node DFs.
        LocalDate mid = REF.plusDays(365 + 182);
        double w = (c.time(mid) - t1) / (t2 - t1);
        assertEquals(Math.exp((1 - w) * Math.log(0.96) + w * Math.log(0.92)), c.discountFactor(mid), 1e-15);
        // Beyond the last node the last forward rate is held flat.
        double lastForward = Math.log(0.96 / 0.92) / (t2 - t1);
        LocalDate far = d("2040-01-15");
        assertEquals(0.92 * Math.exp(-lastForward * (c.time(far) - t2)), c.discountFactor(far), 1e-15);
        assertTrue(c.isExtrapolated(far));
        assertFalse(c.isExtrapolated(d("2026-06-01")));
    }

    @Test
    void curveRejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> DiscountCurve.of(REF, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> DiscountCurve.of(REF, List.of(d("2026-01-15"), d("2026-01-15")), List.of(0.9, 0.8)));
        assertThrows(IllegalArgumentException.class, () -> DiscountCurve.of(REF, List.of(REF), List.of(1.0)));
        assertThrows(IllegalArgumentException.class, () -> DiscountCurve.of(REF, List.of(d("2026-01-15")), List.of(-0.1)));
        assertThrows(IllegalArgumentException.class,
                () -> DiscountCurve.of(REF, List.of(d("2026-01-15")), List.of(Double.NaN)));
        DiscountCurve c = DiscountCurve.of(REF, List.of(d("2026-01-15")), List.of(0.96));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> c.discountFactor(d("2025-01-14")));
        assertTrue(e.getMessage().contains("before the curve reference date"));
    }

    @Test
    void bootstrapRejectsBadInstruments() {
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();
        assertThrows(IllegalArgumentException.class, () -> CurveBootstrapper.bootstrap(REF, List.of(), cal));
        // Two instruments on the same node date.
        assertThrows(IllegalArgumentException.class, () -> CurveBootstrapper.bootstrap(REF, List.of(
                new CurveInstrument.Deposit("A", d("2025-07-15"), 0.04, DayCount.ACT_360),
                new CurveInstrument.Deposit("B", d("2025-07-15"), 0.05, DayCount.ACT_360)), cal));
        // Maturity not after the reference date.
        assertThrows(IllegalArgumentException.class, () -> CurveBootstrapper.bootstrap(REF, List.of(
                new CurveInstrument.Deposit("A", REF, 0.04, DayCount.ACT_360)), cal));
        // 1 + r * tau <= 0.
        assertThrows(IllegalArgumentException.class, () -> CurveBootstrapper.bootstrap(REF, List.of(
                new CurveInstrument.Deposit("A", d("2025-07-15"), -5.0, DayCount.ACT_360)), cal));
        // ICMA needs a schedule; negative or percent-style par coupons.
        assertThrows(IllegalArgumentException.class,
                () -> new CurveInstrument.Deposit("A", d("2025-07-15"), 0.04, DayCount.ACT_ACT_ICMA));
        assertThrows(IllegalArgumentException.class, () -> new CurveInstrument.ParBond("P", d("2030-01-15"), 4.0,
                Frequency.ANNUAL, DayCount.ACT_365F, BusinessDayConvention.UNADJUSTED));
    }

    @Test
    void extremeButConsistentQuotesBootstrap() {
        // DF(1y) = 0.5 from a 100% deposit; a 2y zero-coupon bond at par needs DF(2y) = 1,
        // i.e. a forward of about -69% on the second segment. Solvable, so it must solve.
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();
        CurveBootstrapper.Result r = CurveBootstrapper.bootstrap(REF, List.of(
                new CurveInstrument.Deposit("D", d("2026-01-15"), 1.0, DayCount.ACT_365F),
                new CurveInstrument.ParBond("Z", d("2027-01-15"), 0.0, Frequency.ANNUAL, DayCount.ACT_365F,
                        BusinessDayConvention.UNADJUSTED)), cal);
        assertTrue(r.maxAbsRepricingError() <= 1e-10);
        assertEquals(1.0, r.curve().discountFactor(d("2027-01-15")), 1e-12);
    }

    @Test
    void inconsistentQuotesFailLoudly() {
        // A -50% 1y deposit gives DF(1y) = 2. A 2y annual 60% par bond then already has
        // 60 * 2 = 120 > 100 of PV in its first coupon, so no positive DF(2y) can price it at par.
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();
        SolverException e = assertThrows(SolverException.class, () -> CurveBootstrapper.bootstrap(REF, List.of(
                new CurveInstrument.Deposit("D", d("2026-01-15"), -0.5, DayCount.ACT_365F),
                new CurveInstrument.ParBond("P", d("2027-01-15"), 0.60, Frequency.ANNUAL, DayCount.ACT_365F,
                        BusinessDayConvention.UNADJUSTED)), cal));
        assertTrue(e.getMessage().contains("par bond P"));
    }

    @Test
    void zSpreadRejectsBadTargets() {
        DiscountCurve curve = referenceCurve().curve();
        SettledBond sb = offCurveBond();
        assertThrows(IllegalArgumentException.class, () -> CurvePricer.zSpread(sb, curve, 0.0));
        assertThrows(IllegalArgumentException.class, () -> CurvePricer.zSpread(sb, curve, Double.NaN));
    }

    @Test
    void settlementBeforeCurveReferenceIsRejected() {
        DiscountCurve curve = referenceCurve().curve();
        Bond b = Bond.create("B", 0.05, 100.0, DayCount.ACT_ACT_ICMA, new ScheduleRule(d("2023-06-01"),
                d("2032-06-01"), Frequency.SEMI_ANNUAL, StubType.NONE, false, BusinessDayConvention.UNADJUSTED,
                false), HolidayCalendar.weekendsOnly());
        SettledBond early = BondPricer.settle(b, d("2024-12-31"));
        assertThrows(IllegalArgumentException.class, () -> CurvePricer.dirtyPrice(early, curve));
    }
}
