package com.yubi.bond.engine;

/** Per-record error categories reported in the output. */
public enum ErrorCode {
    /** The record could not be read: missing field, bad number, date or enum, wrong column count. */
    PARSE_ERROR,
    /** Another record already used this id. */
    DUPLICATE_ID,
    /** The calendar named by the record is not in the calendars file. */
    UNKNOWN_CALENDAR,
    /** Fields parsed but the term sheet is invalid (e.g. maturity before issue, coupon out of range, irregular term without a stub). */
    INVALID_TERMS,
    /** Valid terms but cannot be priced as requested (e.g. settlement at or after maturity, date outside calendar coverage). */
    PRICING_ERROR,
    /** The yield or spread solver could not find or converge to a root. */
    SOLVER_ERROR,
    /** Unexpected internal failure; reported, never swallowed. */
    INTERNAL_ERROR
}
