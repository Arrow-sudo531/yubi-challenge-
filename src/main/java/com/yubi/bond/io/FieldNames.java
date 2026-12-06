package com.yubi.bond.io;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Maps the many ways a term-sheet column can be spelt onto the engine's canonical field names, so
 * out-of-sample files with different header styles still load.
 *
 * <ol>
 *   <li>Normalise: strip a byte-order mark, split camelCase, lower-case, turn every run of
 *       non-alphanumerics into {@code _} ({@code "Coupon Rate"}, {@code "couponRate"},
 *       {@code "coupon-rate"} all become {@code coupon_rate}).</li>
 *   <li>Exact canonical name, then the documented alias table ({@code maturity} → {@code maturity_date},
 *       {@code isin} → {@code id}, ...), then the name with underscores removed ({@code stubtype}).</li>
 *   <li>Anything else is <b>near</b> a known field (edit distance ≤ 1, or ≤ 2 for names of 8+ letters, after removing underscores, e.g.
 *       {@code stub_tpye}) or <b>unrelated</b> ({@code issuer}, {@code rating}). A near miss is a probable
 *       typo that would silently fall back to a default, so the caller rejects it; an unrelated column
 *       is ignored and reported as a warning.</li>
 * </ol>
 */
public final class FieldNames {

    /** Outcome for one header name. Exactly one of {@code canonical}, {@code nearMiss} is set, or neither (ignored). */
    public record Resolution(String original, String canonical, String nearMiss) {
        public boolean known() {
            return canonical != null;
        }

        public boolean ignored() {
            return canonical == null && nearMiss == null;
        }
    }

    /** Alias (already normalised) to canonical field. Documented in data/README.md. */
    static final Map<String, String> ALIASES = new TreeMap<>(Map.ofEntries(
            Map.entry("isin", "id"), Map.entry("bond_id", "id"), Map.entry("security_id", "id"),
            Map.entry("instrument_id", "id"), Map.entry("symbol", "id"), Map.entry("name", "id"),
            Map.entry("coupon", "coupon_rate"), Map.entry("cpn", "coupon_rate"), Map.entry("rate", "coupon_rate"),
            Map.entry("annual_coupon", "coupon_rate"), Map.entry("coupon_pct", "coupon_rate"),
            Map.entry("issue", "issue_date"), Map.entry("dated_date", "issue_date"),
            Map.entry("start_date", "issue_date"), Map.entry("interest_start_date", "issue_date"),
            Map.entry("maturity", "maturity_date"), Map.entry("redemption_date", "maturity_date"),
            Map.entry("end_date", "maturity_date"),
            Map.entry("freq", "frequency"), Map.entry("coupon_frequency", "frequency"),
            Map.entry("payment_frequency", "frequency"), Map.entry("coupon_freq", "frequency"),
            Map.entry("daycount", "day_count"), Map.entry("day_count_convention", "day_count"),
            Map.entry("day_count_basis", "day_count"), Map.entry("basis", "day_count"),
            Map.entry("accrual_basis", "day_count"), Map.entry("dcc", "day_count"),
            Map.entry("stub", "stub_type"),
            Map.entry("eom", "end_of_month"),
            Map.entry("business_day_convention", "payment_convention"), Map.entry("bdc", "payment_convention"),
            Map.entry("roll_convention", "payment_convention"),
            Map.entry("holiday_calendar", "calendar"), Map.entry("calendar_name", "calendar"),
            Map.entry("redemption_value", "redemption"), Map.entry("redemption_price", "redemption"),
            Map.entry("settlement", "settlement_date"), Map.entry("settle_date", "settlement_date"),
            Map.entry("value_date", "settlement_date"), Map.entry("pricing_date", "settlement_date"),
            Map.entry("price_type", "quote_type"), Map.entry("quote", "quote_value"),
            Map.entry("price", "clean_price"), Map.entry("market_price", "clean_price"),
            Map.entry("full_price", "dirty_price"), Map.entry("invoice_price", "dirty_price"),
            Map.entry("ytm", "yield"), Map.entry("yield_to_maturity", "yield"),
            Map.entry("amortisation", "amortization"), Map.entry("amortization_schedule", "amortization"),
            Map.entry("amortisation_schedule", "amortization"), Map.entry("sinking_fund", "amortization"),
            Map.entry("calls", "call_schedule"), Map.entry("call_dates", "call_schedule"),
            Map.entry("puts", "put_schedule"), Map.entry("put_dates", "put_schedule")));

    private FieldNames() {
    }

    /** Lower snake case: {@code "Coupon Rate"}, {@code "couponRate"}, {@code "COUPON-RATE"} → {@code coupon_rate}. */
    public static String normalise(String raw) {
        String s = raw.replace("﻿", "").trim();
        s = s.replaceAll("([a-z0-9])([A-Z])", "$1_$2");
        s = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        return s.replaceAll("^_+|_+$", "");
    }

    public static Resolution resolve(String raw, Set<String> fields) {
        String n = normalise(raw);
        if (fields.contains(n)) {
            return new Resolution(raw, n, null);
        }
        String alias = ALIASES.get(n);
        if (alias != null && fields.contains(alias)) {
            return new Resolution(raw, alias, null);
        }
        String squashed = n.replace("_", "");
        String near = null;
        for (String f : new java.util.TreeSet<>(fields)) {
            String fs = f.replace("_", "");
            if (fs.equals(squashed)) {
                return new Resolution(raw, f, null);
            }
            if (near == null && squashed.length() >= 4
                    && editDistance(fs, squashed) <= (squashed.length() >= 8 ? 2 : 1)) {
                near = f;
            }
        }
        return new Resolution(raw, null, near);
    }

    static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int sub = prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(sub, Math.min(prev[j] + 1, cur[j - 1] + 1));
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
