package com.yubi.bond.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Reference values come from QuantLib 1.44 (tests/reference/pricing_reference.py, output in
 * pricing_reference.txt), printed to 12 decimals; hence the 1e-9 tolerance.
 */
class BondPricerTest {

    static final double QL_TOL = 1e-9;

    static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    static Bond bond(String issue, String maturity, Frequency f, StubType stub, double coupon, DayCount dc) {
        return Bond.create("T", coupon, 100.0, dc, new ScheduleRule(d(issue), d(maturity), f, stub, false,
                BusinessDayConvention.UNADJUSTED, false), HolidayCalendar.weekendsOnly());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        // label, issue, maturity, freq, stub, coupon, daycount, settle, yield, dirty, clean, accrued, firstCoupon
        "A 5% semi ICMA,          2024-03-15, 2034-03-15, SEMI_ANNUAL, NONE,      0.05,  ACT_ACT_ICMA,          2026-06-10, 0.0425, 106.091146201597, 104.909080984206, 1.182065217391, 2.500000000000",
        "A' negative yield,       2024-03-15, 2034-03-15, SEMI_ANNUAL, NONE,      0.05,  ACT_ACT_ICMA,          2026-06-10, -0.005, 144.777740776434, 143.595675559043, 1.182065217391, 2.500000000000",
        "B 6.5% annual 30/360,    2023-01-31, 2033-01-31, ANNUAL,      NONE,      0.065, THIRTY_360_BOND_BASIS, 2025-08-29, 0.071,  100.312742790600, 96.539131679489,  3.773611111111, 6.500000000000",
        "C short front semi ICMA, 2024-04-01, 2026-03-15, SEMI_ANNUAL, SHORT_FRONT, 0.05, ACT_ACT_ICMA,         2024-06-01, 0.03,   104.282926475243, 103.454122127417, 0.828804347826, 2.269021739130",
        "D long back qtr 365F,    2024-01-15, 2027-02-28, QUARTERLY,   LONG_BACK, 0.04,  ACT_365F,              2025-05-05, 0.055,  97.643406312548,  97.424228230356,  0.219178082192, 0.997260273973",
    })
    void matchesQuantLib(String label, String issue, String maturity, Frequency f, StubType stub, double coupon,
                         DayCount dc, String settle, double y, double dirty, double clean, double accrued,
                         double firstCoupon) {
        Bond b = bond(issue, maturity, f, stub, coupon, dc);
        SettledBond sb = BondPricer.settle(b, d(settle));
        assertEquals(dirty, BondPricer.dirtyPrice(sb, y), QL_TOL, "dirty");
        assertEquals(clean, BondPricer.cleanPrice(sb, y), QL_TOL, "clean");
        assertEquals(accrued, sb.accruedInterest(), QL_TOL, "accrued");
        assertEquals(firstCoupon, BondPricer.allCashFlows(b).get(0).amount(), QL_TOL, "first coupon");
    }

    @Test
    void accruedInterestByHand() {
        // 5% semi ICMA; period 15 Mar - 15 Sep 2025 = 184 days; 87 days accrued at 10 Jun 2025.
        Bond b = bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        assertEquals(5.0 * 87 / 368, BondPricer.settle(b, d("2025-06-10")).accruedInterest(), 1e-13);
    }

    @Test
    void zeroCouponByHand() {
        Bond z = bond("2024-01-01", "2029-01-01", Frequency.ANNUAL, StubType.NONE, 0.0, DayCount.ACT_ACT_ICMA);
        List<CashFlow> flows = BondPricer.allCashFlows(z);
        assertEquals(1, flows.size());
        assertEquals(CashFlow.Type.REDEMPTION, flows.get(0).type());
        assertEquals(100 / StrictMath.pow(1.04, 5), BondPricer.dirtyPrice(BondPricer.settle(z, d("2024-01-01")), 0.04), 1e-12);
        // Mid-period: 1 Jul 2026 -> 1 Jan 2027 is 184 of 365 days, then 2 whole periods.
        SettledBond mid = BondPricer.settle(z, d("2026-07-01"));
        assertEquals(0.0, mid.accruedInterest());
        assertEquals(100 * StrictMath.pow(1.04, -(2 + 184.0 / 365)), BondPricer.dirtyPrice(mid, 0.04), 1e-12);
        assertEquals(BondPricer.dirtyPrice(mid, 0.04), BondPricer.cleanPrice(mid, 0.04));
    }

    @Test
    void parBondOnCouponDate() {
        Bond b = bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        SettledBond sb = BondPricer.settle(b, d("2026-09-15"));
        assertEquals(0.0, sb.accruedInterest());
        assertEquals(100.0, BondPricer.cleanPrice(sb, 0.05), 1e-11);
    }

    @Test
    void negativeYieldPricesAbovePar() {
        Bond b = bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.0, DayCount.ACT_ACT_ICMA);
        assertTrue(BondPricer.dirtyPrice(BondPricer.settle(b, d("2024-03-15")), -0.01) > 100.0);
    }

    @Test
    void settlementOnOrAfterMaturityIsRejected() {
        Bond b = bond("2024-03-15", "2027-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BondPricer.settle(b, d("2027-03-15")));
        assertTrue(e.getMessage().contains("at or after maturity"));
        assertThrows(IllegalArgumentException.class, () -> BondPricer.settle(b, d("2028-01-01")));
    }

    @Test
    void settlementBeforeIssueIsRejected() {
        Bond b = bond("2024-03-15", "2027-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        assertThrows(IllegalArgumentException.class, () -> BondPricer.settle(b, d("2024-03-14")));
    }

    @Test
    void lastDayBeforeMaturityPricesOnlyFinalFlows() {
        Bond b = bond("2024-03-15", "2027-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        SettledBond sb = BondPricer.settle(b, d("2027-03-14"));
        assertEquals(2, sb.cashFlows().size()); // final coupon + redemption
        // One day of the 181-day period 15 Sep 2026 - 15 Mar 2027 remains: t = 1/181 periods.
        assertEquals(102.5 * StrictMath.pow(1.025, -1.0 / 181), BondPricer.dirtyPrice(sb, 0.05), 1e-12);
    }

    @ParameterizedTest
    @CsvSource({"-2.0, 2", "-2.5, 2", "-1.0, 1", "-4.0, 4"})
    void onePlusYieldOverFNotPositiveIsRejected(double y, int f) {
        Frequency freq = Frequency.parse(String.valueOf(f));
        Bond b = bond("2024-03-15", "2034-03-15", freq, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        SettledBond sb = BondPricer.settle(b, d("2025-01-10"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> BondPricer.dirtyPrice(sb, y));
        assertTrue(e.getMessage().contains("1 + y/f"));
    }

    @Test
    void nonFiniteYieldIsRejected() {
        Bond b = bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 0.05, DayCount.ACT_ACT_ICMA);
        SettledBond sb = BondPricer.settle(b, d("2025-01-10"));
        assertThrows(IllegalArgumentException.class, () -> BondPricer.dirtyPrice(sb, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> BondPricer.dirtyPrice(sb, Double.POSITIVE_INFINITY));
    }

    @Test
    void couponInPercentInsteadOfDecimalIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, 5.0, DayCount.ACT_ACT_ICMA));
        assertTrue(e.getMessage().contains("0.05 = 5%"));
        assertThrows(IllegalArgumentException.class,
                () -> bond("2024-03-15", "2034-03-15", Frequency.SEMI_ANNUAL, StubType.NONE, -0.01, DayCount.ACT_ACT_ICMA));
    }

    @Test
    void cashFlowsAreAuditable() {
        Bond b = bond("2024-04-01", "2026-03-15", Frequency.SEMI_ANNUAL, StubType.SHORT_FRONT, 0.05, DayCount.ACT_ACT_ICMA);
        SettledBond sb = BondPricer.settle(b, d("2024-06-01"));
        CashFlow first = sb.cashFlows().get(0);
        assertEquals(d("2024-09-15"), first.accrualEnd());
        // 1 Jun -> 15 Sep 2024 = 106 days of a 184-day notional period = 106/184 coupon periods.
        assertEquals(106.0 / 184, first.periods(), 1e-15);
        CashFlow last = sb.cashFlows().get(sb.cashFlows().size() - 1);
        assertEquals(CashFlow.Type.REDEMPTION, last.type());
        assertEquals(100.0, last.amount());
    }
}
