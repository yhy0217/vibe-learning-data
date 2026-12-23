#!/usr/bin/env python3
"""Reconciliation checks for the Snowflake Cost Review workbook.

Run automatically by build_workbook.py before a single cell is written. If any
check fails, the build aborts. This exists because the failure mode of this
workbook is not a crash, it is a plausible-looking number that is wrong: a
transposed digit, a row read off the wrong query, a subtotal that quietly
includes its own total row. None of that shows up in a formula error, and a
reader has no way to catch it.

Every check below corresponds to an arithmetic identity that must hold if the
data was transcribed correctly. They are cheap. Run them.

Usage:  python3 checks.py [path-to-data.py-dir]     # standalone
        from checks import run_checks; run_checks(D)  # from the build script
"""
import sys

# Tolerances. Deliberately loose enough to survive rounding, tight enough that
# a genuine transcription error cannot slip through.
CENTS = 2.00  # dollar sums: rounding in the source query
CREDIT_EPS = 0.5  # credit sums
PCT_METER_GAP = 0.04  # metering-vs-invoice gap: rolling hour vs calendar day
RATE_OVERAGE = 1.15  # derived rate this far above contract implies overage


class CheckFailure(Exception):
    pass


def _approx(a, b, tol):
    return abs(a - b) <= tol


def run_checks(D, verbose=True):
    """Return a list of failure strings. Empty list means everything reconciles."""
    f = []
    note = []

    # ---- 0. Is this an unfilled template? ------------------------------
    # Catch this first and say so plainly, rather than emitting twenty
    # downstream failures or a ZeroDivisionError.
    if D.CREDIT_RATE == 0 or not D.BILL or all(x[2] == 0 for x in D.BILL):
        f.append(
            "data.py still holds template placeholders (CREDIT_RATE is 0, or "
            "every BILL cost is 0). Populate it from the query results in "
            "references/queries.sql before building. Field order per structure "
            "is documented in data_template.py."
        )
        if verbose:
            _report(f, note)
        return f

    # ---- 1. Daily spend must sum to the service-type total -------------
    bill_total = sum(x[2] for x in D.BILL)
    daily_total = sum(x[1] for x in D.DAILY)
    if not _approx(bill_total, daily_total, max(CENTS, bill_total * 0.001)):
        f.append(
            "Daily spend does not sum to the service-type total: "
            f"BILL={bill_total:,.2f} vs DAILY={daily_total:,.0f} "
            f"(difference {bill_total - daily_total:,.2f}). One of the two was "
            "mis-transcribed, or the two queries used different date windows."
        )

    # ---- 2. Day count must match the daily series ----------------------
    if len(D.DAILY) != D.DAYS:
        f.append(
            f"DAYS is {D.DAYS} but DAILY has {len(D.DAILY)} rows. Every "
            "per-day and annualised figure in the workbook is wrong if "
            "these disagree."
        )

    # ---- 3. Derived credit rate must be sane ---------------------------
    wm = [x for x in D.BILL if x[0] == "WAREHOUSE_METERING"]
    if not wm:
        f.append(
            "No WAREHOUSE_METERING row in BILL. The credit rate cannot be derived."
        )
    else:
        cost, qty = wm[0][2], wm[0][3]
        if qty <= 0:
            f.append("WAREHOUSE_METERING usage quantity is zero or negative.")
        else:
            derived = cost / qty
            if not _approx(derived, D.CREDIT_RATE, 0.01):
                f.append(
                    f"CREDIT_RATE is {D.CREDIT_RATE} but the invoice implies "
                    f"{derived:.4f} ({cost:,.2f} / {qty:,.3f}). Never hardcode "
                    "the rate; derive it."
                )
            if derived > 2.01 * RATE_OVERAGE:
                note.append(
                    f"Derived credit rate {derived:.4f} is well above the $2.01 "
                    "contract rate. The account is probably in overage; every "
                    "forward-looking figure needs a caveat saying so."
                )

    # ---- 4. Warehouse credits must reconcile to the invoice ------------
    if wm:
        invoiced = wm[0][3]
        summed = sum(w[8] for w in D.WAREHOUSES)  # credits_compute
        gap = abs(summed - invoiced) / invoiced if invoiced else 0
        if invoiced and gap > PCT_METER_GAP:
            f.append(
                f"Warehouse compute credits ({summed:,.1f}) are {gap:.1%} from "
                f"invoiced WAREHOUSE_METERING ({invoiced:,.1f}). A gap under "
                f"{PCT_METER_GAP:.0%} is expected (rolling hour vs calendar day); "
                "more than that means warehouses are missing from the list."
            )

    # ---- 5. Per-warehouse identity: attributed + idle == compute -------
    for w in D.WAREHOUSES:
        name, compute, attributed, idle = w[0], w[8], w[10], w[12]
        if not _approx(attributed + idle, compute, max(CREDIT_EPS, compute * 0.01)):
            f.append(
                f"{name}: attributed ({attributed:,.1f}) + idle ({idle:,.1f}) "
                f"= {attributed + idle:,.1f}, but compute credits are "
                f"{compute:,.1f}. Idle is defined as compute minus attributed, "
                "so these cannot disagree."
            )

    # ---- 6. No duplicate warehouses ------------------------------------
    names = [w[0] for w in D.WAREHOUSES]
    dupes = {n for n in names if names.count(n) > 1}
    if dupes:
        f.append(
            f"Duplicate warehouse rows: {sorted(dupes)}. Totals will double-count."
        )

    # ---- 7. Top-N tabs cannot exceed the attributed total --------------
    owner_sum = sum(o[1] for o in D.OWNERS)
    if D.ATTRIB_TOTAL_CREDITS and owner_sum > D.ATTRIB_TOTAL_CREDITS * 1.001:
        f.append(
            f"Top-40 owners sum to {owner_sum:,.1f} credits, more than the "
            f"{D.ATTRIB_TOTAL_CREDITS:,.1f} attributed in total. A row is "
            "duplicated or the total is wrong."
        )
    dag_sum = sum(d[3] for d in D.DAGS)
    if D.ATTRIB_TOTAL_CREDITS and dag_sum > D.ATTRIB_TOTAL_CREDITS * 1.001:
        f.append(
            f"Top-40 workloads sum to {dag_sum:,.1f} credits, more than the "
            f"{D.ATTRIB_TOTAL_CREDITS:,.1f} attributed in total."
        )

    # ---- 8. Attribution coverage must be internally consistent ---------
    if D.METERED_CREDITS and D.ATTRIB_TOTAL_CREDITS > D.METERED_CREDITS * 1.001:
        f.append(
            f"Attributed credits ({D.ATTRIB_TOTAL_CREDITS:,.1f}) exceed metered "
            f"({D.METERED_CREDITS:,.1f}). Attribution is a subset of metering."
        )
    if D.ATTRIB_UNTAGGED_CREDITS > D.ATTRIB_TOTAL_CREDITS:
        f.append("Untagged credits exceed total attributed credits.")

    # ---- 9. Warehouse Sensitivity internal identities ------------------
    for c in getattr(D, "CAP_SENSITIVITY", []):
        nm, wl, p0, p1, p2 = c[0], c[7], c[8], c[9], c[10]
        crit, p2cr, total = c[11], c[12], c[6]
        if p0 + p1 + p2 != wl:
            f.append(
                f"{nm} sensitivity: P0+P1+P2 = {p0 + p1 + p2} but workload "
                f"count is {wl}. Every workload must land in exactly one tier."
            )
        if not _approx(crit + p2cr, total, max(CREDIT_EPS, total * 0.01)):
            f.append(
                f"{nm} sensitivity: critical ({crit:,.0f}) + P2 ({p2cr:,.0f}) "
                f"= {crit + p2cr:,.0f}, but total credits are {total:,.0f}."
            )

    # ---- 10. Storage sanity --------------------------------------------
    for db in D.STORAGE_DB:
        name, active, failsafe = db[0], db[1], db[2]
        if active < 0 or failsafe < 0:
            f.append(f"{name}: negative storage bytes.")
        if active > 0 and failsafe / active > 5:
            note.append(
                f"{name}: fail-safe is {failsafe / active:.1f}x active. Real, but "
                "verify it is not a database mid-deletion, where fail-safe is "
                "inflated for 7 days. Plot the 120-day trend before writing it up."
            )

    # ---- 11. Spill ratios ----------------------------------------------
    for row in D.SPILL_WH:
        if row[1] <= 0:
            f.append(f"{row[0]}: zero bytes scanned but present in the spill table.")

    # ---- 12. Growth series must be three weeks -------------------------
    for row in getattr(D, "GROWTH_WH", []) + getattr(D, "GROWTH_OWNER", []):
        if len(row) != 4:
            f.append(f"Growth row {row[0]} does not have exactly three weekly values.")

    # ---- 13. Sustained-growth flag must not be silently dropped --------
    flagged = []
    for row in getattr(D, "GROWTH_OWNER", []) + getattr(D, "GROWTH_WH", []):
        nm, w1, w2, w3 = row
        if w1 and w2 and w1 > 0 and w2 > 0:
            g1, g2 = w2 / w1 - 1, w3 / w2 - 1
            if g1 > 0.30 and g2 > 0.30:
                flagged.append((nm, w1, w2, w3, g1, g2))
    if flagged:
        note.append(
            "Sustained-growth threshold crossed (>30% for two consecutive weeks). "
            "These MUST appear as a flag in the recommendations, and you must ask "
            "the user before building any cap-sensitivity modelling: "
            + "; ".join(
                f"{n} {a:,.0f}->{b:,.0f}->{c:,.0f} (+{x:.1%}, +{y:.1%})"
                for n, a, b, c, x, y in flagged
            )
        )

    if verbose:
        _report(f, note)
    return f


def _report(failures, notes):
    for n in notes:
        print("NOTE:  " + n)
    if failures:
        print("\nRECONCILIATION FAILED (%d):" % len(failures))
        for x in failures:
            print("  FAIL: " + x)
    else:
        print("Reconciliation: all checks passed.")


def assert_ok(D):
    """Abort the build if anything fails to reconcile."""
    failures = run_checks(D)
    if failures:
        raise CheckFailure(
            "%d reconciliation check(s) failed. The workbook was NOT written. "
            "Fix the data, do not loosen the check: every one of these is an "
            "arithmetic identity that holds when the numbers are right." % len(failures)
        )


if __name__ == "__main__":
    if len(sys.argv) > 1:
        sys.path.insert(0, sys.argv[1])
    import data as D

    sys.exit(1 if run_checks(D) else 0)
