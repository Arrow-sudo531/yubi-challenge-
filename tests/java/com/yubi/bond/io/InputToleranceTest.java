package com.yubi.bond.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.engine.BondRecord;
import com.yubi.bond.engine.ErrorCode;
import com.yubi.bond.engine.Quote;
import com.yubi.bond.instrument.DatedAmount;
import com.yubi.bond.schedule.Frequency;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Out-of-sample term sheets: other header styles, aliases, delimiters, date and rate formats, and the
 * JSON wrapper form must all load to exactly the same bond as the canonical CSV; probable typos must
 * still be rejected rather than defaulted.
 */
class InputToleranceTest {

    static final LocalDate SETTLE = LocalDate.of(2026, 12, 4);
    static final Map<String, HolidayCalendar> CALS = CalendarReader.builtIn();
    static final String CANONICAL = "id,coupon_rate,issue_date,maturity_date,frequency,day_count,quote_type,quote_value\n"
            + "B1,0.0725,2025-01-15,2030-01-15,SEMI_ANNUAL,ACT/ACT ICMA,CLEAN,99.5\n";

    static TermSheetReader.Result read(String name, String text) {
        return TermSheetReader.read(InputFile.of(name, text.getBytes(StandardCharsets.UTF_8)));
    }

    static BondRecord.Valid valid(TermSheetReader.Result r) {
        BondRecord rec = BondRecordParser.parse(r.records(), CALS, SETTLE).get(0);
        if (rec instanceof BondRecord.Invalid inv) {
            throw new AssertionError(inv.code() + ": " + inv.message());
        }
        return (BondRecord.Valid) rec;
    }

    @Test
    void headerStylesAliasesAndFormatsGiveTheSameBond() {
        BondRecord.Valid expected = valid(read("t.csv", CANONICAL));
        List<String> variants = List.of(
                "﻿ISIN,Coupon Rate,Issue Date,Maturity Date,Coupon Frequency,Day Count Convention,Price\n"
                        + "B1,7.25%,15-01-2025,15/01/2030,Semi-Annual,Actual/Actual (ICMA),99.5\n",
                "bondId;couponRate;issueDate;maturity;freq;basis;cleanPrice\n"
                        + "B1;0.0725;20250115;2030/01/15;2;ACT/ACT;99.5\n",
                "id\tcoupon\tissue\tmaturity\tfrequency\tdaycount\tprice_type\tquote\n"
                        + "B1\t7.25%\t15 Jan 2025\t15-January-2030\tHALF_YEARLY\tact/act icma\tclean price\t99.5\n");
        for (String v : variants) {
            BondRecord.Valid got = valid(read("t.csv", v));
            assertEquals(expected.bond(), got.bond(), v);
            assertEquals(expected.quote(), got.quote(), v);
        }
    }

    @Test
    void unrelatedColumnsAreIgnoredWithAWarningButTyposAreRejected() {
        TermSheetReader.Result r = read("t.csv", "id,issuer,rating,coupon_rate,issue_date,maturity_date,frequency,"
                + "day_count,quote_type,quote_value\nB1,ACME,AAA,0.0725,2025-01-15,2030-01-15,2,ACT/ACT ICMA,CLEAN,99.5\n");
        valid(r);
        assertEquals(List.of("t.csv: column 'issuer' ignored: not a term-sheet field",
                "t.csv: column 'rating' ignored: not a term-sheet field"), r.warnings());

        InputFormatException e = assertThrows(InputFormatException.class, () -> read("t.csv",
                CANONICAL.replace("day_count", "day_cuont")));
        assertTrue(e.getMessage().contains("did you mean 'day_count'"), e.getMessage());
        assertThrows(InputFormatException.class, () -> read("t.csv", CANONICAL.replace("coupon_rate", "copon_rate")));
    }

    @Test
    void anExactColumnWinsOverAnAlias() {
        TermSheetReader.Result r = read("t.csv", "name,id,coupon_rate,issue_date,maturity_date,frequency,day_count,"
                + "quote_type,quote_value\nGovt 7.25% 2030,B1,0.0725,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5\n");
        assertEquals("B1", valid(r).id());
        assertTrue(r.warnings().get(0).contains("column 'name' ignored: field 'id' already given by column 'id'"),
                r.warnings().toString());
    }

    @Test
    void quoteShorthandColumns() {
        String head = "id,coupon_rate,issue_date,maturity_date,frequency,day_count,";
        String row = "B1,0.05,2025-01-15,2030-01-15,2,30/360,";
        assertEquals(new Quote(Quote.Type.CLEAN, 99.5), valid(read("t.csv", head + "clean_price\n" + row + "99.5\n")).quote());
        assertEquals(new Quote(Quote.Type.DIRTY, 101.0), valid(read("t.csv", head + "dirty_price\n" + row + "101\n")).quote());
        assertEquals(new Quote(Quote.Type.YIELD, 0.0612), valid(read("t.csv", head + "ytm\n" + row + "6.12%\n")).quote());
        List<BondRecord> both = BondRecordParser.parse(read("t.csv", head + "clean_price,yield\n" + row + "99.5,0.05\n")
                .records(), CALS, SETTLE);
        assertEquals(ErrorCode.PARSE_ERROR, assertInstanceOf(BondRecord.Invalid.class, both.get(0)).code());
    }

    @Test
    void dateFormats() {
        LocalDate d = LocalDate.of(2026, 12, 4);
        for (String s : List.of("2026-12-04", "2026/12/04", "20261204", "2026-12-04T00:00:00", "04-12-2026",
                "4/12/2026", "04.12.2026", "04-Dec-2026", "4 December 2026", "4 dec 2026")) {
            assertEquals(d, Fields.parseDate("f", s), s);
        }
        for (String s : List.of("12/24/2026", "2026-02-30", "31-04-2026", "2026-12-04T10:30", "4 Dex 2026",
                "Dec 4 2026", "26-12-04")) {
            assertThrows(IllegalArgumentException.class, () -> Fields.parseDate("f", s), s);
        }
    }

    @Test
    void conventionAliases() {
        assertEquals(DayCount.ACT_365F, DayCount.fromLabel("Actual/365 Fixed"));
        assertEquals(DayCount.ACT_360, DayCount.fromLabel("A/360"));
        assertEquals(DayCount.ACT_ACT_ICMA, DayCount.fromLabel("ACT/ACT ISMA"));
        assertEquals(DayCount.THIRTY_360_BOND_BASIS, DayCount.fromLabel("30/360 Bond Basis"));
        for (String bad : List.of("30E/360", "ACT/ACT ISDA", "30/360 ISDA", "ACT/364")) {
            assertThrows(IllegalArgumentException.class, () -> DayCount.fromLabel(bad), bad);
        }
        assertEquals(Frequency.SEMI_ANNUAL, Frequency.parse("half-yearly"));
        assertEquals(Frequency.ANNUAL, Frequency.parse("Yearly"));
        assertEquals(Frequency.QUARTERLY, Frequency.parse("Q"));
        assertThrows(IllegalArgumentException.class, () -> Frequency.parse("weekly"));
    }

    @Test
    void schedulesFromCsvAndJsonAgree() {
        String head = "id,coupon_rate,issue_date,maturity_date,frequency,day_count,quote_type,quote_value,"
                + "amortization,call_schedule,put_schedule\n";
        BondRecord.Valid csv = valid(read("t.csv", head + "B1,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5,"
                + "2027-01-15:25|2028-01-15:25,2028-01-15=101; 2029-01-15=100,2027-07-15:100\n"));
        BondRecord.Valid json = valid(read("t.json", """
                {"bonds": [{"id": "B1", "coupon_rate": 0.05, "issue_date": "2025-01-15", "maturity_date": "2030-01-15",
                  "frequency": 2, "day_count": "30/360", "clean_price": 99.5,
                  "amortization": [{"date": "2027-01-15", "amount": 25}, {"date": "2028-01-15", "amount": 25}],
                  "calls": [{"date": "2028-01-15", "price": 101}, {"date": "2029-01-15", "price": 100}],
                  "put_schedule": "2027-07-15:100"}]}"""));
        assertEquals(csv.bond(), json.bond());
        assertEquals(List.of(new DatedAmount(LocalDate.of(2027, 1, 15), 25.0),
                new DatedAmount(LocalDate.of(2028, 1, 15), 25.0)), csv.bond().amortization());
        assertEquals(2, csv.bond().calls().size());

        List<BondRecord> bad = BondRecordParser.parse(read("t.csv", head
                + "X1,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5,2027-02-15:25,,\n"
                + "X2,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5,,2028-01-15,\n").records(), CALS, SETTLE);
        assertEquals(ErrorCode.INVALID_TERMS, assertInstanceOf(BondRecord.Invalid.class, bad.get(0)).code());
        assertEquals(ErrorCode.PARSE_ERROR, assertInstanceOf(BondRecord.Invalid.class, bad.get(1)).code());
    }
}
