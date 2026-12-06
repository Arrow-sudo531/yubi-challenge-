package com.yubi.bond.io;

import com.yubi.bond.calendar.BusinessDayConvention;
import com.yubi.bond.calendar.HolidayCalendar;
import com.yubi.bond.daycount.DayCount;
import com.yubi.bond.engine.BondRecord;
import com.yubi.bond.engine.ErrorCode;
import com.yubi.bond.engine.Quote;
import com.yubi.bond.instrument.Bond;
import com.yubi.bond.instrument.DatedAmount;
import com.yubi.bond.schedule.Frequency;
import com.yubi.bond.schedule.ScheduleRule;
import com.yubi.bond.schedule.StubType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns raw term-sheet records into {@link BondRecord}s. Each record is validated on its own; a bad
 * record becomes {@link BondRecord.Invalid} with a code and message and never stops the batch.
 *
 * <p>Error codes: unreadable or missing fields give PARSE_ERROR; an unknown calendar name gives
 * UNKNOWN_CALENDAR; terms that parse but are inconsistent (maturity not after issue, coupon outside
 * [0, 1], irregular term with stub NONE, schedule date outside calendar coverage, an amortization or
 * call/put date that is not a coupon date) give INVALID_TERMS;
 * a repeated id gives DUPLICATE_ID on every occurrence after the first.
 */
public final class BondRecordParser {

    private BondRecordParser() {
    }

    /**
     * @param calendars          calendars by name (WEEKENDS_ONLY is always available)
     * @param defaultSettlement  used when a record has no settlement_date; may be null (then it is required)
     */
    public static List<BondRecord> parse(List<RawRecord> raws, Map<String, HolidayCalendar> calendars,
                                         LocalDate defaultSettlement) {
        List<BondRecord> out = new ArrayList<>(raws.size());
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < raws.size(); i++) {
            RawRecord raw = raws.get(i);
            String id = raw.fields().getOrDefault("id", "");
            if (id.isBlank()) {
                id = "<line " + raw.line() + ">";
            }
            BondRecord rec = parseOne(i, id, raw, calendars, defaultSettlement);
            if (rec instanceof BondRecord.Valid && !seen.add(id)) {
                rec = new BondRecord.Invalid(i, id, raw.line(), ErrorCode.DUPLICATE_ID,
                        "id '" + id + "' already used by an earlier record");
            }
            out.add(rec);
        }
        return out;
    }

    private static BondRecord parseOne(int index, String id, RawRecord raw, Map<String, HolidayCalendar> calendars,
                                       LocalDate defaultSettlement) {
        if (raw.structuralError() != null) {
            return invalid(index, id, raw, ErrorCode.PARSE_ERROR, raw.structuralError());
        }
        Fields f = new Fields(raw.fields());
        double coupon;
        double redemption;
        LocalDate issue;
        LocalDate maturity;
        Frequency frequency;
        DayCount dayCount;
        StubType stub;
        boolean eom;
        boolean adjustAccrual;
        BusinessDayConvention bdc;
        String calendarName;
        LocalDate settlement;
        Quote quote;
        List<DatedAmount> amortization;
        List<DatedAmount> calls;
        List<DatedAmount> puts;
        try {
            f.text("id");
            coupon = f.rate("coupon_rate");
            issue = f.date("issue_date");
            maturity = f.date("maturity_date");
            frequency = f.parsed("frequency", Frequency::parse);
            dayCount = f.parsed("day_count", DayCount::fromLabel);
            stub = f.parsed("stub_type", StubType::parse, StubType.NONE);
            eom = f.bool("end_of_month", false);
            bdc = f.parsed("payment_convention", BusinessDayConvention::parse, BusinessDayConvention.FOLLOWING);
            calendarName = f.text("calendar", "WEEKENDS_ONLY");
            adjustAccrual = f.bool("adjust_accrual", false);
            redemption = f.number("redemption", 100.0);
            if (f.has("settlement_date")) {
                settlement = f.date("settlement_date");
            } else if (defaultSettlement != null) {
                settlement = defaultSettlement;
            } else {
                throw new IllegalArgumentException("missing required field 'settlement_date' "
                        + "(no market data reference date to default to)");
            }
            quote = quote(f);
            amortization = f.has("amortization") ? Schedules.parse("amortization", f.text("amortization")) : List.of();
            calls = f.has("call_schedule") ? Schedules.parse("call_schedule", f.text("call_schedule")) : List.of();
            puts = f.has("put_schedule") ? Schedules.parse("put_schedule", f.text("put_schedule")) : List.of();
        } catch (IllegalArgumentException e) {
            return invalid(index, id, raw, ErrorCode.PARSE_ERROR, e.getMessage());
        }
        HolidayCalendar calendar = calendars.get(calendarName);
        if (calendar == null) {
            return invalid(index, id, raw, ErrorCode.UNKNOWN_CALENDAR,
                    "calendar '" + calendarName + "' is not defined; known: " + new java.util.TreeSet<>(calendars.keySet()));
        }
        try {
            ScheduleRule rule = new ScheduleRule(issue, maturity, frequency, stub, eom, bdc, adjustAccrual);
            Bond bond = Bond.create(id, coupon, redemption, dayCount, rule, calendar, amortization, calls, puts);
            return new BondRecord.Valid(index, id, raw.line(), bond, settlement, quote);
        } catch (IllegalArgumentException e) {
            return invalid(index, id, raw, ErrorCode.INVALID_TERMS, e.getMessage());
        }
    }

    /**
     * The quote: {@code quote_type} + {@code quote_value}, or exactly one of the shorthand columns
     * {@code clean_price}, {@code dirty_price}, {@code yield}. Yields may be written as decimals or with %.
     */
    static Quote quote(Fields f) {
        List<String> shorthand = new ArrayList<>();
        for (String s : List.of("clean_price", "dirty_price", "yield")) {
            if (f.has(s)) {
                shorthand.add(s);
            }
        }
        Quote.Type qt;
        String valueField;
        if (f.has("quote_type") || f.has("quote_value")) {
            if (!shorthand.isEmpty()) {
                throw new IllegalArgumentException("give either quote_type + quote_value or one of clean_price, "
                        + "dirty_price, yield; got both (" + String.join(", ", shorthand) + ")");
            }
            qt = f.parsed("quote_type", Quote::parseType);
            valueField = "quote_value";
        } else if (shorthand.size() == 1) {
            valueField = shorthand.get(0);
            qt = switch (valueField) {
                case "clean_price" -> Quote.Type.CLEAN;
                case "dirty_price" -> Quote.Type.DIRTY;
                default -> Quote.Type.YIELD;
            };
        } else if (shorthand.isEmpty()) {
            throw new IllegalArgumentException("missing quote: give quote_type + quote_value, or one of "
                    + "clean_price, dirty_price, yield");
        } else {
            throw new IllegalArgumentException("more than one quote given (" + String.join(", ", shorthand)
                    + "); give exactly one");
        }
        double qv = qt == Quote.Type.YIELD ? f.rate(valueField) : f.number(valueField);
        try {
            return new Quote(qt, qv);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("field '" + valueField + "': " + e.getMessage(), e);
        }
    }

    private static BondRecord.Invalid invalid(int index, String id, RawRecord raw, ErrorCode code, String msg) {
        return new BondRecord.Invalid(index, id, raw.line(), code, msg);
    }
}
