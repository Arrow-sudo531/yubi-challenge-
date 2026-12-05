"""Independent cross-check of ScheduleGeneratorTest and HolidayCalendarTest expected values
using QuantLib-Python.

Run:  pip install QuantLib==1.44 && python tests/reference/schedule_reference.py
Mapping to QuantLib: short front = DateGeneration.Backward; short back = Forward;
long front = Backward with firstDate; long back = Forward with nextToLastDate.
Output is recorded in tests/reference/schedule_reference.txt. Exit code non-zero on mismatch.
"""
import sys

import QuantLib as ql


def d(iso):
    y, m, dd = map(int, iso.split("-"))
    return ql.Date(dd, m, y)


def iso(qd):
    return f"{qd.year():04d}-{qd.month():02d}-{qd.dayOfMonth():02d}"


FREQ = {"S": ql.Period(6, ql.Months), "Q": ql.Period(3, ql.Months), "M": ql.Period(1, ql.Months)}


def schedule(issue, mat, freq, rule, eom, first=None, next_to_last=None):
    s = ql.Schedule(d(issue), d(mat), FREQ[freq], ql.NullCalendar(), ql.Unadjusted, ql.Unadjusted, rule, eom,
                    d(first) if first else ql.Date(), d(next_to_last) if next_to_last else ql.Date())
    return [iso(x) for x in s]


B, F = ql.DateGeneration.Backward, ql.DateGeneration.Forward
schedule_cases = [
    ("regular semi", schedule("2024-03-15", "2027-03-15", "S", B, False),
     ["2024-03-15", "2024-09-15", "2025-03-15", "2025-09-15", "2026-03-15", "2026-09-15", "2027-03-15"]),
    ("short front", schedule("2024-04-01", "2026-03-15", "S", B, False),
     ["2024-04-01", "2024-09-15", "2025-03-15", "2025-09-15", "2026-03-15"]),
    ("long front", schedule("2024-04-01", "2026-03-15", "S", B, False, first="2025-03-15"),
     ["2024-04-01", "2025-03-15", "2025-09-15", "2026-03-15"]),
    ("short back", schedule("2024-03-15", "2026-02-01", "S", F, False),
     ["2024-03-15", "2024-09-15", "2025-03-15", "2025-09-15", "2026-02-01"]),
    ("long back", schedule("2024-03-15", "2026-02-01", "S", F, False, next_to_last="2025-03-15"),
     ["2024-03-15", "2024-09-15", "2025-03-15", "2026-02-01"]),
    ("single short", schedule("2024-01-10", "2024-05-15", "S", B, False), ["2024-01-10", "2024-05-15"]),
    ("EOM on", schedule("2024-04-30", "2026-04-30", "S", B, True),
     ["2024-04-30", "2024-10-31", "2025-04-30", "2025-10-31", "2026-04-30"]),
    ("EOM off", schedule("2024-04-30", "2026-04-30", "S", B, False),
     ["2024-04-30", "2024-10-30", "2025-04-30", "2025-10-30", "2026-04-30"]),
    ("Feb EOM on", schedule("2026-02-28", "2027-02-28", "Q", B, True),
     ["2026-02-28", "2026-05-31", "2026-08-31", "2026-11-30", "2027-02-28"]),
    ("Feb EOM off", schedule("2026-02-28", "2027-02-28", "Q", B, False),
     ["2026-02-28", "2026-05-28", "2026-08-28", "2026-11-28", "2027-02-28"]),
]
monthly = schedule("2024-01-31", "2024-12-31", "M", B, False)
schedule_cases.append(("monthly no drift (first 4)", monthly[:4], ["2024-01-31", "2024-02-29", "2024-03-31", "2024-04-30"]))
schedule_cases.append(("monthly count", [str(len(monthly) - 1)], ["11"]))

cal = ql.BespokeCalendar("TEST")
cal.addWeekend(ql.Saturday)
cal.addWeekend(ql.Sunday)
for h in ["2024-03-29", "2024-08-30", "2024-12-25", "2024-12-26", "2025-01-01"]:
    cal.addHoliday(d(h))
BDC = {"FOLLOWING": ql.Following, "MODIFIED_FOLLOWING": ql.ModifiedFollowing, "PRECEDING": ql.Preceding,
       "UNADJUSTED": ql.Unadjusted}
calendar_cases = [
    ("2024-08-31", "FOLLOWING", "2024-09-02"), ("2024-08-31", "MODIFIED_FOLLOWING", "2024-08-29"),
    ("2024-08-31", "PRECEDING", "2024-08-29"), ("2024-12-25", "FOLLOWING", "2024-12-27"),
    ("2024-12-25", "PRECEDING", "2024-12-24"), ("2024-03-30", "FOLLOWING", "2024-04-01"),
    ("2024-03-30", "MODIFIED_FOLLOWING", "2024-03-28"), ("2025-01-01", "PRECEDING", "2024-12-31"),
    ("2025-01-01", "FOLLOWING", "2025-01-02"), ("2024-08-31", "UNADJUSTED", "2024-08-31"),
    ("2024-06-12", "MODIFIED_FOLLOWING", "2024-06-12"),
]

bad = 0
total = 0
print(f"QuantLib {ql.__version__}")
for label, got, expected in schedule_cases:
    total += 1
    ok = got == expected
    bad += not ok
    print(f"{'OK      ' if ok else 'MISMATCH'} schedule {label:<28} quantlib={got}" + ("" if ok else f" test={expected}"))
for date, conv, expected in calendar_cases:
    total += 1
    got = iso(cal.adjust(d(date), BDC[conv]))
    ok = got == expected
    bad += not ok
    print(f"{'OK      ' if ok else 'MISMATCH'} adjust {date} {conv:<19} quantlib={got} test={expected}")
print(f"{total - bad}/{total} match")
sys.exit(1 if bad else 0)
