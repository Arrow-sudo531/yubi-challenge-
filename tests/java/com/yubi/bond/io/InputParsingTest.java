package com.yubi.bond.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.engine.BondRecord;
import com.yubi.bond.engine.ErrorCode;
import com.yubi.bond.engine.Quote;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InputParsingTest {

    private static final String HEADER = "id,coupon_rate,issue_date,maturity_date,frequency,day_count,quote_type,quote_value";
    private static final LocalDate SETTLE = LocalDate.of(2026, 12, 4);
    private static final Map<String, HolidayCalendar> CALS = CalendarReader.builtIn();

    private static InputFile file(String name, String text) {
        return InputFile.of(name, text.getBytes(StandardCharsets.UTF_8));
    }

    private static List<BondRecord> parseCsv(String... rows) {
        return BondRecordParser.parse(TermSheetReader.read(file("t.csv", HEADER + "\n" + String.join("\n", rows)))
                .records(), CALS, SETTLE);
    }

    private static BondRecord.Invalid invalid(BondRecord r) {
        return assertInstanceOf(BondRecord.Invalid.class, r);
    }

    // ---- CSV splitting --------------------------------------------------------------------------

    @Test
    void csvHandlesQuotesCommentsBlankLinesAndLineNumbers() {
        List<CsvReader.Row> rows = CsvReader.parse("# note\na,b\n\n\"x,1\",\"say \"\"hi\"\"\"\r\n# c\n3,4\n").rows();
        assertEquals(2, rows.size());
        assertEquals(4, rows.get(0).line());
        assertEquals("x,1", rows.get(0).fields().get("a"));
        assertEquals("say \"hi\"", rows.get(0).fields().get("b"));
        assertEquals(6, rows.get(1).line());
    }

    @Test
    void csvStructuralErrorsAreRowErrorsNotExceptions() {
        List<CsvReader.Row> rows = CsvReader.parse("a,b\n1\n\"open,2\n1,2,3\n").rows();
        assertEquals("expected 2 fields, found 1", rows.get(0).error());
        assertEquals("unterminated quoted field", rows.get(1).error());
        assertEquals("expected 2 fields, found 3", rows.get(2).error());
    }

    @Test
    void csvWithoutHeaderOrWithDuplicateColumnsIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> CsvReader.parse("# only comments\n\n"));
        assertThrows(IllegalArgumentException.class, () -> CsvReader.parse("a,A\n1,2\n"));
    }

    @Test
    void misspeltCsvColumnRejectsTheFileInsteadOfSilentlyUsingDefaults() {
        InputFormatException e = assertThrows(InputFormatException.class,
                () -> TermSheetReader.read(file("t.csv", HEADER + ",stub_tpye\n")));
        assertTrue(e.getMessage().contains("stub_tpye"), e.getMessage());
        // also when every data row is malformed (regression: the check used to wait for a good row)
        assertThrows(InputFormatException.class,
                () -> TermSheetReader.read(file("t.csv", HEADER + ",stub_tpye\nonly-one-field\n")));
    }

    // ---- field validation -----------------------------------------------------------------------

    @Test
    void validCsvRecordUsesDocumentedDefaults() {
        BondRecord.Valid v = assertInstanceOf(BondRecord.Valid.class,
                parseCsv("B1,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5").get(0));
        assertEquals("B1", v.id());
        assertEquals(2, v.line());
        assertEquals(SETTLE, v.settlement());
        assertEquals(new Quote(Quote.Type.CLEAN, 99.5), v.quote());
        assertEquals(100.0, v.bond().redemption());
        assertEquals("NONE", v.bond().scheduleRule().stubType().name());
        assertEquals("FOLLOWING", v.bond().scheduleRule().paymentConvention().name());
    }

    @Test
    void numbersMustBePlainFiniteDecimals() {
        for (String bad : List.of("5pct", "5%%", "0x1p-4", "NaN", "Infinity", "1,000", "1e999", "- 1", "")) {
            String row = "B,\"" + bad + "\",2025-01-15,2030-01-15,2,30/360,CLEAN,99.5";
            BondRecord.Invalid inv = invalid(parseCsv(row).get(0));
            assertEquals(ErrorCode.PARSE_ERROR, inv.code(), bad);
            assertTrue(inv.message().contains("coupon_rate"), inv.message());
        }
        assertInstanceOf(BondRecord.Valid.class, parseCsv("B,5e-2,2025-01-15,2030-01-15,2,30/360,CLEAN,.995e2").get(0));
        // A percent sign is explicit, so it is read as /100; a bare 5 is never rescaled and fails the range check.
        BondRecord.Valid pct = assertInstanceOf(BondRecord.Valid.class,
                parseCsv("B,5%,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5").get(0));
        assertEquals(0.05, pct.bond().couponRate());
        assertEquals(ErrorCode.INVALID_TERMS,
                invalid(parseCsv("B,5,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5").get(0)).code());
    }

    @Test
    void eachFailureGetsTheRightCodeAndTheBatchContinues() {
        List<BondRecord> recs = parseCsv(
                "OK1,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5",
                "BADDATE,0.05,2025-01-15,2030-02-29,2,30/360,CLEAN,99.5",
                "BADFREQ,0.05,2025-01-15,2030-01-15,3,30/360,CLEAN,99.5",
                "BADDC,0.05,2025-01-15,2030-01-15,2,ACT/ACT ISDA,CLEAN,99.5",
                "BADQ,0.05,2025-01-15,2030-01-15,2,30/360,MID,99.5",
                "ZEROPRICE,0.05,2025-01-15,2030-01-15,2,30/360,DIRTY,0",
                "BACKWARDS,0.05,2030-01-15,2025-01-15,2,30/360,CLEAN,99.5",
                "IRREG,0.05,2025-03-01,2030-01-15,2,30/360,CLEAN,99.5",
                "OK1,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5",
                "SHORT,0.05",
                "OK2,0,2025-01-15,2030-01-15,1,ACT/365F,YIELD,-0.01");
        List<ErrorCode> codes = recs.stream()
                .map(r -> r instanceof BondRecord.Invalid i ? i.code() : null).toList();
        assertEquals(java.util.Arrays.asList(null, ErrorCode.PARSE_ERROR, ErrorCode.PARSE_ERROR,
                ErrorCode.PARSE_ERROR, ErrorCode.PARSE_ERROR, ErrorCode.PARSE_ERROR, ErrorCode.INVALID_TERMS,
                ErrorCode.INVALID_TERMS, ErrorCode.DUPLICATE_ID, ErrorCode.PARSE_ERROR, null), codes);
        for (int i = 0; i < recs.size(); i++) {
            assertEquals(i, recs.get(i).index());
            assertEquals(i + 2, recs.get(i).line());
        }
        assertEquals("<line 11>", recs.get(9).id());
    }

    @Test
    void unknownCalendarIsReportedPerRecord() {
        String h = HEADER + ",calendar\n";
        List<BondRecord> recs = BondRecordParser.parse(TermSheetReader.read(file("t.csv",
                h + "B,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5,MOON\n")).records(), CALS, SETTLE);
        BondRecord.Invalid inv = invalid(recs.get(0));
        assertEquals(ErrorCode.UNKNOWN_CALENDAR, inv.code());
        assertTrue(inv.message().contains("MOON"));
    }

    @Test
    void settlementIsRequiredWhenThereIsNoMarketReferenceDate() {
        List<BondRecord> recs = BondRecordParser.parse(TermSheetReader.read(file("t.csv",
                HEADER + "\nB,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5\n")).records(), CALS, null);
        assertTrue(invalid(recs.get(0)).message().contains("settlement_date"));
    }

    // ---- JSON term sheets -----------------------------------------------------------------------

    @Test
    void jsonAndCsvGiveTheSameRecords() {
        String json = """
                [
                  {"id": "B1", "coupon_rate": 0.05, "issue_date": "2025-01-15", "maturity_date": "2030-01-15",
                   "frequency": 2, "day_count": "30/360", "quote_type": "CLEAN", "quote_value": 99.5,
                   "end_of_month": false, "settlement_date": null}
                ]""";
        BondRecord.Valid fromJson = assertInstanceOf(BondRecord.Valid.class,
                BondRecordParser.parse(TermSheetReader.read(file("t.json", json)).records(), CALS, SETTLE).get(0));
        BondRecord.Valid fromCsv = assertInstanceOf(BondRecord.Valid.class,
                parseCsv("B1,0.05,2025-01-15,2030-01-15,2,30/360,CLEAN,99.5").get(0));
        assertEquals(fromCsv.bond(), fromJson.bond());
        assertEquals(fromCsv.quote(), fromJson.quote());
        assertEquals(2, fromJson.line()); // line where the object starts
    }

    @Test
    void jsonRecordErrorsArePerRecord() {
        String json = """
                [
                  {"id": "TYPO", "coupon_rate": 0.05, "stub_tpye": "SHORT_FRONT"},
                  [1, 2],
                  {"id": "NESTED", "coupon_rate": {"value": 0.05}},
                  {"id": "OK", "coupon_rate": 0.05, "issue_date": "2025-01-15", "maturity_date": "2030-01-15",
                   "frequency": "SEMI_ANNUAL", "day_count": "30/360", "quote_type": "YIELD", "quote_value": 0.05}
                ]""";
        List<BondRecord> recs = BondRecordParser.parse(TermSheetReader.read(file("t.json", json)).records(), CALS, SETTLE);
        assertTrue(invalid(recs.get(0)).message().contains("stub_tpye"));
        assertEquals(ErrorCode.PARSE_ERROR, invalid(recs.get(1)).code());
        assertTrue(invalid(recs.get(2)).message().contains("coupon_rate"));
        assertInstanceOf(BondRecord.Valid.class, recs.get(3));
        assertEquals(List.of(2, 3, 4, 5), recs.stream().map(BondRecord::line).toList());
    }

    @Test
    void malformedJsonFilesAreRejectedWholesale() {
        for (String bad : List.of("{\"id\": 1}", "[{\"id\": \"a\", \"id\": \"b\"}]", "[{\"id\": \"a\"}", "[] []",
                "[{\"coupon_rate\": NaN}]")) {
            assertThrows(InputFormatException.class, () -> TermSheetReader.read(file("t.json", bad)), bad);
        }
        assertThrows(InputFormatException.class, () -> TermSheetReader.read(file("t.txt", "")));
    }

    // ---- other inputs ---------------------------------------------------------------------------

    @Test
    void inputFileHashesRawBytesAndRejectsBadUtf8() {
        InputFile f = InputFile.of("x", "abc".getBytes(StandardCharsets.UTF_8));
        // SHA-256("abc"), FIPS 180-2 appendix B.1
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", f.sha256());
        assertThrows(InputFormatException.class, () -> InputFile.of("x", new byte[] {(byte) 0xC3, (byte) 0x28}));
        assertEquals("a", InputFile.of("x", new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a'}).text());
    }

    @Test
    void calendarsAreInputDataAndBadCalendarsAreRejected() {
        Map<String, HolidayCalendar> cals = CalendarReader.read(file("c.json", """
                {"calendars": [{"name": "X", "weekend": ["FRIDAY", "SATURDAY"], "coverage_start": "2026-01-01",
                                "coverage_end": "2026-12-31", "holidays": ["2026-12-25"]}]}"""));
        assertEquals(java.util.Set.of("X", "WEEKENDS_ONLY"), cals.keySet());
        HolidayCalendar x = cals.get("X");
        assertTrue(x.isBusinessDay(LocalDate.of(2026, 12, 6))); // Sunday is a working day here
        assertTrue(!x.isBusinessDay(LocalDate.of(2026, 12, 25)));
        for (String bad : List.of(
                "{\"calendars\": [{\"name\": \"WEEKENDS_ONLY\", \"weekend\": [], \"coverage_start\": \"2026-01-01\", \"coverage_end\": \"2026-12-31\", \"holidays\": []}]}",
                "{\"calendars\": [{\"name\": \"Y\", \"weekend\": [\"FUNDAY\"], \"coverage_start\": \"2026-01-01\", \"coverage_end\": \"2026-12-31\", \"holidays\": []}]}",
                "{\"calendars\": [{\"name\": \"Y\", \"weekend\": [], \"coverage_start\": \"2026-01-01\", \"coverage_end\": \"2026-12-31\", \"holidays\": [\"2027-01-01\"]}]}",
                "{\"cals\": []}")) {
            assertThrows(InputFormatException.class, () -> CalendarReader.read(file("c.json", bad)), bad);
        }
    }

    @Test
    void badMarketInstrumentMakesCurveUnavailableButNotTheRun() {
        MarketDataReader.Snapshot s = MarketDataReader.read(file("m.json", """
                {"snapshot_id": "S1", "reference_date": "2026-12-04", "instruments": [
                  {"type": "DEPOSIT", "id": "D", "maturity": "2027-03-04", "rate": 0.05, "day_count": "ACT/360"},
                  {"type": "SWAP", "id": "S"}]}"""));
        assertEquals("S1", s.snapshotId());
        assertEquals(LocalDate.of(2026, 12, 4), s.referenceDate());
        assertTrue(s.instrumentError().contains("instruments[1]"), s.instrumentError());
        assertTrue(s.instruments().isEmpty());

        MarketDataReader.Snapshot ok = MarketDataReader.read(file("m.json", """
                {"snapshot_id": "S1", "reference_date": "2026-12-04", "instruments": [
                  {"type": "DEPOSIT", "id": "D", "maturity": "2027-03-04", "rate": 0.05, "day_count": "ACT/360"},
                  {"type": "PAR_BOND", "id": "B", "maturity": "2028-12-04", "coupon_rate": 0.05,
                   "frequency": "SEMI_ANNUAL", "day_count": "30/360"}]}"""));
        assertNull(ok.instrumentError());
        assertEquals(2, ok.instruments().size());

        assertThrows(InputFormatException.class, () -> MarketDataReader.read(file("m.json",
                "{\"reference_date\": \"2026-12-04\", \"instruments\": []}")));
        assertThrows(InputFormatException.class, () -> MarketDataReader.read(file("m.json",
                "{\"snapshot_id\": \"S\", \"reference_date\": \"04/12/2026\", \"instruments\": []}")));
    }

    @Test
    void demandReaderKeepsNotesAndReportsBadRows() {
        DemandReader.Demand d = DemandReader.read(file("d.csv",
                "# SYNTHETIC test\nprice,quantity\n100,10\n101,-1\n102,x\n103,9.5\n"));
        assertEquals(List.of("SYNTHETIC test"), d.notes());
        assertEquals(2, d.observations().size());
        assertEquals(List.of(4, 5), d.rejected().stream().map(DemandReader.RowError::line).toList());
        // no recognisable price/quantity column, or two quantity columns: rejected, never guessed
        assertThrows(InputFormatException.class, () -> DemandReader.read(file("d.csv", "cost,amount\n1,2\n")));
        assertThrows(InputFormatException.class, () -> DemandReader.read(file("d.csv", "price,qty,units\n1,2,3\n")));
    }
}
