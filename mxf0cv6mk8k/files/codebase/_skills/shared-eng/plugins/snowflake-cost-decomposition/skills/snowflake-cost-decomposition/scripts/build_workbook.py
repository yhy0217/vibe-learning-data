#!/usr/bin/env python3
"""Build the Snowflake Cost Review workbook. Pure renderer: holds no analysis.

Usage:  python3 build_workbook.py <output.xlsx> [dir-containing-data.py]

Every number, every finding, every recommendation and every footnote lives in
data.py. Copy data_template.py to data.py and populate it from
references/queries.sql. checks.py runs first and aborts on any failure.

Then recalculate with the xlsx skill's recalc.py. openpyxl writes formulas with
no cached values, so an un-recalculated workbook reads as empty to pandas and
most previewers.
"""
import os
import re
import sys

if len(sys.argv) > 2:
    sys.path.insert(0, sys.argv[2])
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import checks
import data as D
import openpyxl
from openpyxl.chart import LineChart, Reference
from openpyxl.styles import Alignment, Border, Font, PatternFill, Side
from openpyxl.utils import get_column_letter

# Reconciliation runs before a single cell is written. A workbook whose numbers
# do not tie is worse than no workbook: it looks authoritative and is wrong.
checks.assert_ok(D)

OUT = sys.argv[1] if len(sys.argv) > 1 else "Snowflake_Cost_Review.xlsx"

# ---------- palette: muted earth tones, dark text on pale fills ----------
# Only the two darkest fills (NAVY, BLUE) carry white text. Everything else
# pairs a pale fill with its own dark ink, so nothing depends on white-on-colour.
NAVY = "3A4A5C"  # header fill
BLUE = "5A7184"  # section band fill
STEEL = "5A7184"  # tab colour for data sheets
BAND = "F4F6F7"  # row banding
RULE = "D8DEE3"
INK = "2B3A45"

RED = "E0BFB4"  # severity chip, high
RED_SOFT = "F0DCD5"  # cell fill, problem
RED_TX = "8C3A28"
AMBER = "EFDDBC"  # severity chip, watch
AMBER_SOFT = "F7EBD6"  # cell fill, watch
AMBER_TX = "8A6320"
GREEN = "D4E0CB"  # severity chip, healthy
GREEN_SOFT = "E2EADB"  # cell fill, healthy
GREEN_TX = "4C6340"
GREY_TXT = "5C6B77"

F = "Arial"
H1 = Font(name=F, size=20, bold=True, color=NAVY)
# Narrative carries semantic severity tokens, not hex. Map them here so the
# palette can change without touching a word of the analysis.
SEV_FILL = {"high": RED, "watch": AMBER, "healthy": GREEN, "neutral": BAND}
SEV_SOFT = {
    "high": RED_SOFT,
    "watch": AMBER_SOFT,
    "healthy": GREEN_SOFT,
    "neutral": BAND,
}
SEV_TX = {"high": RED_TX, "watch": AMBER_TX, "healthy": GREEN_TX, "neutral": INK}


def sev(token, soft=False):
    """Resolve a narrative severity token to a fill colour."""
    table = SEV_SOFT if soft else SEV_FILL
    if token not in table:
        raise KeyError(
            "Unknown severity token %r in narrative. Use one of %s"
            % (token, sorted(table))
        )
    return table[token]


CHIP_TX = {
    RED: RED_TX,
    AMBER: AMBER_TX,
    GREEN: GREEN_TX,
    RED_SOFT: RED_TX,
    AMBER_SOFT: AMBER_TX,
    GREEN_SOFT: GREEN_TX,
    BAND: INK,
}
H2 = Font(name=F, size=13, bold=True, color="FFFFFF")
H3 = Font(name=F, size=11, bold=True, color=NAVY)
HDR = Font(name=F, size=10, bold=True, color="FFFFFF")
BODY = Font(name=F, size=10)
BODY_B = Font(name=F, size=10, bold=True)
SMALL = Font(name=F, size=9, color=GREY_TXT)
SMALL_I = Font(name=F, size=9, italic=True, color=GREY_TXT)
BIG_NUM = Font(name=F, size=18, bold=True, color=NAVY)
KPI_LBL = Font(name=F, size=9, bold=True, color=GREY_TXT)

fill_navy = PatternFill("solid", fgColor=NAVY)
fill_blue = PatternFill("solid", fgColor=BLUE)
fill_band = PatternFill("solid", fgColor=BAND)
fill_red = PatternFill("solid", fgColor=RED)
fill_red_s = PatternFill("solid", fgColor=RED_SOFT)
fill_amber = PatternFill("solid", fgColor=AMBER)
fill_amber_s = PatternFill("solid", fgColor=AMBER_SOFT)
fill_green = PatternFill("solid", fgColor=GREEN)
fill_green_s = PatternFill("solid", fgColor=GREEN_SOFT)

thin = Side(style="thin", color=RULE)
box = Border(left=thin, right=thin, top=thin, bottom=thin)
bottom_rule = Border(bottom=Side(style="medium", color=NAVY))

WRAP = Alignment(wrap_text=True, vertical="top")
WRAP_C = Alignment(wrap_text=True, vertical="center")
CTR = Alignment(horizontal="center", vertical="center")
RIGHT = Alignment(horizontal="right", vertical="center")

MONEY = '$#,##0;($#,##0);"-"'
MONEY2 = '$#,##0.00;($#,##0.00);"-"'
NUM = '#,##0;(#,##0);"-"'
NUM1 = '#,##0.0;(#,##0.0);"-"'
PCT = '0.0%;(0.0%);"-"'
MULT = "0.0x"

wb = openpyxl.Workbook()
wb.remove(wb.active)

# Method tab layout: labels in col B, values in col C, starting row 7
RATE = "Method!$C$7"
STORAGE_RATE_C = "Method!$C$8"
DAYS_C = "Method!$C$9"

_BILL_TOTAL = sum(b[2] for b in D.BILL)
_STORAGE_COST = next((b[2] for b in D.BILL if b[0] == "STORAGE"), 0.0)
_STORAGE_SHARE = _STORAGE_COST / _BILL_TOTAL if _BILL_TOTAL else 0.0
_SPILL_DAYS = getattr(D, "SPILL_DAYS", 3)
_BILL_QTY = {b[0]: b[3] for b in D.BILL}
_BILL_COST = {b[0]: b[2] for b in D.BILL}
_ESPRESSO = [w for w in D.WAREHOUSES if "ESPRESSO" in w[0]]
_ESPRESSO_PREFIXED = [w for w in _ESPRESSO if w[0].startswith("_ESPRESSO_AI_")]
_STORAGE_ALLOC = sum(x[1] + x[2] for x in D.STORAGE_DB) * D.STORAGE_RATE / 30 * D.DAYS
_RELIABILITY_DAYS = getattr(D, "RELIABILITY_DAYS", 7)

# Full Bill layout, derived. Data starts at row 6 (title 2-3, blank 4, header 5)
# and the TOTAL row sits immediately after the last service type. The Executive
# Summary is written before the Full Bill tab, so these cannot be read back from
# it; BILL_FIRST is asserted against the real value when that tab is built.
BILL_FIRST = 6
BILL_LAST = BILL_FIRST + len(D.BILL) - 1
BILL_TOTAL_ROW = BILL_FIRST + len(D.BILL)
BILL_SUM = f"SUM('Full Bill'!C{BILL_FIRST}:C{BILL_LAST})"
BILL_OTHERS = f"SUM('Full Bill'!C{BILL_FIRST + 3}:C{BILL_LAST})"


def sheet(name, widths, tab_color=NAVY):
    ws = wb.create_sheet(name)
    ws.sheet_properties.tabColor = tab_color
    for i, w in enumerate(widths, start=1):
        ws.column_dimensions[get_column_letter(i)].width = w
    ws.sheet_view.showGridLines = False
    return ws


def title(ws, row, text, sub=None, span=8):
    ws.cell(row, 1, text).font = H1
    ws.row_dimensions[row].height = 26
    if sub:
        ws.cell(row + 1, 1, sub).font = SMALL
        ws.row_dimensions[row + 1].height = 13
        return row + 3
    return row + 2


def band(ws, row, text, span):
    c = ws.cell(row, 1, text)
    c.font = H2
    c.fill = fill_blue
    c.alignment = Alignment(vertical="center", indent=1)
    ws.row_dimensions[row].height = 22
    for i in range(2, span + 1):
        ws.cell(row, i).fill = fill_blue
    return row + 1


def header(ws, row, cols, span_widths=None):
    for i, h in enumerate(cols, start=1):
        c = ws.cell(row, i, h)
        c.font = HDR
        c.fill = fill_navy
        c.alignment = Alignment(wrap_text=True, vertical="center", horizontal="center")
        c.border = box
    ws.row_dimensions[row].height = 30
    return row + 1


def row_out(
    ws, row, vals, fmts=None, banded=False, fills=None, bold=False, wrap_cols=()
):
    for i, v in enumerate(vals, start=1):
        c = ws.cell(row, i, v)
        c.font = BODY_B if bold else BODY
        c.border = box
        if banded:
            c.fill = fill_band
        if fills and fills.get(i):
            c.fill = fills[i]
        if fmts and i <= len(fmts) and fmts[i - 1]:
            c.number_format = fmts[i - 1]
            c.alignment = RIGHT
        if i in wrap_cols:
            c.alignment = WRAP
    return row + 1


def note(ws, row, text, span=8, italic=True):
    c = ws.cell(row, 1, text)
    c.font = SMALL_I if italic else SMALL
    c.alignment = WRAP
    ws.merge_cells(start_row=row, start_column=1, end_row=row, end_column=span)
    ws.row_dimensions[row].height = max(13, 12 * (len(text) // (span * 16) + 1))
    return row + 1


# =====================================================================
# 1. START HERE
# =====================================================================
ws = sheet("Start Here", [3, 30, 30, 30, 30, 30], NAVY)
r = 2
ws.cell(r, 2, "Snowflake Cost Review").font = Font(
    name=F, size=26, bold=True, color=NAVY
)
ws.row_dimensions[r].height = 34
r += 1
ws.cell(r, 2, f"{D.DAYS} days: {D.WINDOW_START} to {D.WINDOW_END}").font = Font(
    name=F, size=13, color=STEEL
)
r += 2

for col in range(2, 7):
    ws.cell(r, col).border = bottom_rule
r += 2

intro = [
    (
        "What this is",
        f"A complete picture of what Faire spent on Snowflake over the last {D.DAYS} days, who spent it, "
        "and what we can do about it. Every number comes straight from Snowflake's own billing and "
        "usage tables. Nothing here is estimated unless a cell says so.",
    ),
    (
        "How to read it",
        "Tabs are ordered from summary to detail. Blue tabs are narrative, grey tabs are data. "
        "Amber cells mean 'worth a look'. Red cells mean 'this is the problem'. Green means "
        "healthy.",
    ),
]
for h, t in intro:
    ws.cell(r, 2, h).font = H3
    c = ws.cell(r, 3, t)
    c.font = BODY
    c.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=6)
    ws.row_dimensions[r].height = 46
    r += 1

r += 1
r = band(ws, r, "  What is in each tab", 6)
r += 1

toc = [
    (
        "Executive Summary",
        f"The headline numbers and the {len(D.FINDINGS)} things that matter.",
        "Narrative",
    ),
    (
        "Recommendations",
        "Ranked actions with owner, dollar value and effort.",
        "Narrative",
    ),
    ("Full Bill", "Every line on the Snowflake invoice, largest first.", "Data"),
    ("Cost by Warehouse", "Spend, size, settings and idle time per warehouse.", "Data"),
    (
        "Warehouse Sensitivity",
        "What each warehouse is exposed to if caps were applied.",
        "Data",
    ),
    ("Idle Analysis", "Compute we paid for but did not use.", "Data"),
    ("Cost by Owner", "Which team or person the spend belongs to.", "Data"),
    ("Cost by Workload", "Which pipeline (Airflow DAG) the spend belongs to.", "Data"),
    ("Query Patterns", "The most expensive repeating query shapes.", "Data"),
    ("Disk Spill", "Queries too big for memory, the largest structural waste.", "Data"),
    ("Storage", "The 25% of the bill that is not compute.", "Data"),
    ("Reliability", "Failure rates and long-running queries.", "Data"),
    ("Growth Watch", "Week-over-week movement, and what is accelerating.", "Data"),
    ("Method", "Exactly how every number was produced, and its caveats.", "Reference"),
]
r = header(ws, r, ["", "Tab", "What it answers", "Type", "", ""])
for i, (t, w, k) in enumerate(toc):
    ws.cell(r, 2, t).font = BODY_B
    ws.cell(r, 2).border = box
    c = ws.cell(r, 3, w)
    c.font = BODY
    c.border = box
    c.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=5)
    for cc in range(3, 6):
        ws.cell(r, cc).border = box
    ws.cell(r, 6, k).font = BODY
    ws.cell(r, 6).border = box
    ws.cell(r, 6).alignment = CTR
    if i % 2:
        for cc in range(2, 7):
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 16
    r += 1

r += 1
ws.cell(
    r,
    2,
    f"Rebuilt from live Snowflake data on {D.GENERATED_ON}. Replaces the manual "
    "SNOWFLAKE_COST_FINDINGS snapshot process.",
).font = SMALL_I
ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=6)

# =====================================================================
# 2. EXECUTIVE SUMMARY
# =====================================================================
ws = sheet("Executive Summary", [3, 26, 15, 15, 15, 15, 15, 15], NAVY)
r = 2
ws.cell(r, 2, "Executive Summary").font = H1
ws.row_dimensions[r].height = 28
r += 1
ws.cell(
    r, 2, f"All figures cover {D.DAYS} days, {D.WINDOW_START} to {D.WINDOW_END}."
).font = SMALL
r += 2

# KPI strip
kpis = [
    (f"TOTAL SPEND, {D.DAYS} DAYS", f"={BILL_SUM}", MONEY),
    ("MONTHLY RUN RATE", f"={BILL_SUM}/{DAYS_C}*30", MONEY),
    ("ANNUALISED", f"={BILL_SUM}/{DAYS_C}*365", MONEY),
    ("COMPUTE SHARE", f"='Full Bill'!C{BILL_FIRST}/{BILL_SUM}", PCT),
    ("STORAGE SHARE", f"='Full Bill'!C{BILL_FIRST + 1}/{BILL_SUM}", PCT),
]
c0 = 2
for lbl, formula, fmt in kpis:
    lc = ws.cell(r, c0, lbl)
    lc.font = KPI_LBL
    lc.alignment = CTR
    lc.fill = fill_band
    lc.border = box
    vc = ws.cell(r + 1, c0, formula)
    vc.font = BIG_NUM
    vc.number_format = fmt
    vc.alignment = CTR
    vc.fill = fill_band
    vc.border = box
    c0 += 1
ws.row_dimensions[r].height = 22
ws.row_dimensions[r + 1].height = 30
r += 3

r = band(ws, r, "  Where the money goes", 8)
r += 1
ws.cell(
    r,
    2,
    "Compute is just under two thirds of the bill and storage is a quarter. "
    "Everything else together is under 10%.",
).font = BODY
ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=8)
r += 2

r = header(
    ws,
    r,
    ["", "Category", f"Cost ({D.DAYS}d)", "% of bill", "Monthly", "Annualised", "", ""],
)
cats = [
    ("Warehouse compute", f"='Full Bill'!C{BILL_FIRST}"),
    ("Storage", f"='Full Bill'!C{BILL_FIRST + 1}"),
    ("Query acceleration", f"='Full Bill'!C{BILL_FIRST + 2}"),
    ("All other services", f"={BILL_OTHERS}"),
]
first = r
for i, (n, f_) in enumerate(cats):
    ws.cell(r, 2, n).font = BODY_B
    ws.cell(r, 3, f_).number_format = MONEY
    ws.cell(r, 4, f"=C{r}/$C${first + len(cats)}").number_format = PCT
    ws.cell(r, 5, f"=C{r}/{DAYS_C}*30").number_format = MONEY
    ws.cell(r, 6, f"=C{r}/{DAYS_C}*365").number_format = MONEY
    for cc in range(2, 7):
        cell = ws.cell(r, cc)
        cell.border = box
        if not cell.font.bold:
            cell.font = BODY
        if i % 2:
            cell.fill = fill_band
    r += 1
ws.cell(r, 2, "TOTAL").font = BODY_B
ws.cell(r, 3, f"=SUM(C{first}:C{r - 1})").number_format = MONEY
ws.cell(r, 4, 1).number_format = PCT
ws.cell(r, 5, f"=C{r}/{DAYS_C}*30").number_format = MONEY
ws.cell(r, 6, f"=C{r}/{DAYS_C}*365").number_format = MONEY
for cc in range(2, 7):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
r += 2

r = band(ws, r, f"  The {len(D.FINDINGS)} things that matter", 8)
r += 1

findings = D.FINDINGS
r = header(ws, r, ["", "#", "Finding", "", "", "", "", ""])
for num, head, body_txt, colour in findings:
    ws.cell(r, 2, num).font = Font(name=F, size=14, bold=True, color=SEV_TX[colour])
    ws.cell(r, 2).fill = PatternFill("solid", fgColor=sev(colour))
    ws.cell(r, 2).alignment = CTR
    ws.cell(r, 2).border = box
    hc = ws.cell(r, 3, head)
    hc.font = H3
    hc.alignment = Alignment(wrap_text=True, vertical="center")
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=8)
    for cc in range(3, 9):
        ws.cell(r, cc).border = box
        ws.cell(r, cc).fill = PatternFill("solid", fgColor=BAND)
    ws.row_dimensions[r].height = 18
    r += 1
    bc = ws.cell(r, 3, body_txt)
    bc.font = BODY
    bc.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=8)
    for cc in range(2, 9):
        ws.cell(r, cc).border = box
    ws.row_dimensions[r].height = 46
    r += 1

r += 1
r = band(ws, r, "  What we are asking for", 8)
r += 1
asks = D.ASKS
r = header(ws, r, ["", "Who", "Ask", "", "", "Value", "", ""])
for i, (who, ask, val) in enumerate(asks):
    ws.cell(r, 2, who).font = BODY_B
    c = ws.cell(r, 3, ask)
    c.font = BODY
    c.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=5)
    ws.cell(r, 6, val).font = BODY_B
    ws.merge_cells(start_row=r, start_column=6, end_row=r, end_column=8)
    for cc in range(2, 9):
        ws.cell(r, cc).border = box
        if i % 2:
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 28
    r += 1

# =====================================================================
# 3. RECOMMENDATIONS
# =====================================================================
ws = sheet("Recommendations", [4, 7, 30, 44, 15, 24, 12, 18], NAVY)
r = title(
    ws,
    2,
    "Recommendations and Actions",
    "Ranked by value. Every dollar figure is derived from the data tabs in this workbook. "
    "Confidence says how sure we are that acting actually produces the saving; effort and "
    "owner are judgement calls.",
)

recs = D.RECOMMENDATIONS

r = header(
    ws,
    r,
    [
        "",
        "ID",
        "Recommendation",
        "What we found and what to do",
        "Value",
        "Confidence in the saving",
        "Effort",
        "Owner",
    ],
)
for i, (rid, head, body_txt, val, conf, effort, owner, colour) in enumerate(recs):
    ws.cell(r, 2, rid).font = Font(name=F, size=11, bold=True, color=SEV_TX[colour])
    ws.cell(r, 2).fill = PatternFill("solid", fgColor=sev(colour))
    ws.cell(r, 2).alignment = CTR
    hc = ws.cell(r, 3, head)
    hc.font = BODY_B
    hc.alignment = WRAP
    bc = ws.cell(r, 4, body_txt)
    bc.font = BODY
    bc.alignment = WRAP
    vc = ws.cell(r, 5, val)
    vc.font = BODY_B
    vc.alignment = WRAP
    lvl, why = conf.split("|", 1)
    cfill = {"HIGH": GREEN_SOFT, "MEDIUM": AMBER_SOFT, "LOW": RED_SOFT, "N/A": BAND}[
        lvl
    ]
    ctx = {"HIGH": GREEN_TX, "MEDIUM": AMBER_TX, "LOW": RED_TX, "N/A": GREY_TXT}[lvl]
    cc_ = ws.cell(r, 6, lvl + "\n" + why)
    cc_.font = Font(name=F, size=9, color=ctx)
    cc_.alignment = WRAP
    cc_.fill = PatternFill("solid", fgColor=cfill)
    ws.cell(r, 7, effort).font = BODY
    ws.cell(r, 7).alignment = WRAP_C
    ws.cell(r, 8, owner).font = BODY
    ws.cell(r, 8).alignment = WRAP_C
    for cc in range(2, 9):
        ws.cell(r, cc).border = box
        if i % 2 and cc > 2 and cc != 6:
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 96
    r += 1

r += 1
r = note(
    ws,
    r,
    "Confidence is about the saving, not the diagnosis. HIGH means the mechanism is "
    "deterministic and the number would survive an audit. MEDIUM means the cost is "
    "measured but the size of the recovery depends on a decision nobody has made yet. "
    "LOW means we can see a problem but cannot yet put a defensible number on fixing "
    "it. Rank by value and confidence together: R2 at HIGH is worth doing before R1 "
    "at MEDIUM even though R1 is larger.",
    span=8,
)
r += 1
r = note(
    ws,
    r,
    getattr(
        D,
        "SCOPE_NOTE",
        "Note on scope: warehouse cap enforcement and cap-sensitivity modelling "
        "(what-if analysis of specific credit-quota levels) are deliberately not in "
        "this workbook. Cap-sensitivity modelling can be produced as a follow-on if "
        "wanted. The Warehouse Sensitivity tab shows what would be exposed if caps "
        "were applied, without recommending any particular level.",
    ),
    span=8,
    italic=True,
)

# =====================================================================
# 4. FULL BILL
# =====================================================================
ws = sheet("Full Bill", [4, 34, 15, 12, 15, 15, 14, 62], STEEL)
r = title(
    ws,
    2,
    "Full Bill by Service Type",
    "Source: SNOWFLAKE.ORGANIZATION_USAGE.USAGE_IN_CURRENCY_DAILY, the authoritative "
    "billing view. This is what Snowflake invoices, not an estimate.",
)
hdr_row = r
r = header(
    ws,
    r,
    [
        "",
        "Service",
        f"Cost ({D.DAYS}d)",
        "% of bill",
        "Monthly run rate",
        "Annualised",
        "Usage",
        "What it is",
    ],
)
first = r
assert first == BILL_FIRST, (
    f"Full Bill data starts at row {first} but the Executive Summary formulas "
    f"assume {BILL_FIRST}. Update BILL_FIRST."
)
for i, (_svc, nice, cost, qty, unit, nt) in enumerate(D.BILL):
    ws.cell(r, 2, nice).font = BODY_B
    ws.cell(r, 3, cost).number_format = MONEY2
    ws.cell(r, 4, f"=C{r}/$C${first + len(D.BILL)}").number_format = PCT
    ws.cell(r, 5, f"=C{r}/{DAYS_C}*30").number_format = MONEY
    ws.cell(r, 6, f"=C{r}/{DAYS_C}*365").number_format = MONEY
    ws.cell(r, 7, f"{qty:,.0f} {unit}").font = BODY
    ws.cell(r, 7).alignment = RIGHT
    nc = ws.cell(r, 8, nt)
    nc.font = SMALL
    nc.alignment = WRAP
    for cc in range(2, 9):
        ws.cell(r, cc).border = box
        if cc not in (2, 8):
            ws.cell(r, cc).font = BODY
        if i % 2:
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 24 if nt else 15
    r += 1

ws.cell(r, 2, "TOTAL").font = BODY_B
ws.cell(r, 3, f"=SUM(C{first}:C{r - 1})").number_format = MONEY2
ws.cell(r, 4, 1).number_format = PCT
ws.cell(r, 5, f"=C{r}/{DAYS_C}*30").number_format = MONEY
ws.cell(r, 6, f"=C{r}/{DAYS_C}*365").number_format = MONEY
for cc in range(2, 9):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
total_row = r
r += 2

r = band(ws, r, "  Effective unit rates, derived from the invoice", 8)
r += 1
rate_rows = [
    (
        "Compute credit",
        f"=C{BILL_FIRST}/{_BILL_QTY.get('WAREHOUSE_METERING', 1)}",
        MONEY2,
        f"${_BILL_COST.get('WAREHOUSE_METERING', 0):,.2f} of warehouse metering / "
        f"{_BILL_QTY.get('WAREHOUSE_METERING', 0):,.3f} credits",
    ),
    (
        "Query acceleration credit",
        f"=C{BILL_FIRST + 2}/{_BILL_QTY.get('QUERY_ACCELERATION', 1)}",
        MONEY2,
        f"${_BILL_COST.get('QUERY_ACCELERATION', 0):,.2f} / "
        f"{_BILL_QTY.get('QUERY_ACCELERATION', 0):,.3f} credits. Same rate as compute: "
        "no premium for acceleration.",
    ),
    (
        "Storage, per TB-month",
        f"=C{BILL_FIRST + 1}/{_BILL_QTY.get('STORAGE', 1)}",
        MONEY2,
        f"${_BILL_COST.get('STORAGE', 0):,.2f} / "
        f"{_BILL_QTY.get('STORAGE', 0):,.3f} TB-months",
    ),
]
r = header(ws, r, ["", "Unit", "Rate", "", "", "", "", "Derivation"])
for i, (n, f_, fmt, der) in enumerate(rate_rows):
    ws.cell(r, 2, n).font = BODY_B
    ws.cell(r, 3, f_).number_format = fmt
    c = ws.cell(r, 8, der)
    c.font = SMALL
    c.alignment = WRAP
    for cc in range(2, 9):
        ws.cell(r, cc).border = box
        if i % 2:
            ws.cell(r, cc).fill = fill_band
    r += 1
r = note(
    ws,
    r,
    "These rates are calculated from actual invoiced dollars divided by actual metered "
    "usage, so they already blend committed-capacity and overage pricing. The contracted "
    + D.NOTE_CONTRACT_RATES,
    span=8,
)
r += 1

r = band(ws, r, "  Daily spend", 8)
r += 1
dr = header(ws, r, ["", "Date", "Total cost", "", "", "", "", ""])
d_first = dr
for i, (dt, cost) in enumerate(D.DAILY):
    ws.cell(dr, 2, dt).font = BODY
    ws.cell(dr, 3, cost).number_format = MONEY
    for cc in range(2, 4):
        ws.cell(dr, cc).border = box
        if i % 2:
            ws.cell(dr, cc).fill = fill_band
    dr += 1
ws.cell(dr, 2, "Average / day").font = BODY_B
ws.cell(dr, 3, f"=AVERAGE(C{d_first}:C{dr - 1})").number_format = MONEY
for cc in range(2, 4):
    ws.cell(dr, cc).font = BODY_B
    ws.cell(dr, cc).fill = fill_amber_s
    ws.cell(dr, cc).border = box

chart = LineChart()
chart.title = f"Daily Snowflake spend ({D.DAYS} days)"
chart.height = 7.5
chart.width = 20
chart.y_axis.numFmt = "$#,##0"
chart.y_axis.title = "Cost per day"
ref = Reference(ws, min_col=3, min_row=d_first - 1, max_row=dr - 1)
cats_ref = Reference(ws, min_col=2, min_row=d_first, max_row=dr - 1)
chart.add_data(ref, titles_from_data=True)
chart.set_categories(cats_ref)
ws.add_chart(chart, f"E{d_first}")

# =====================================================================
# 5. COST BY WAREHOUSE
# =====================================================================
ws = sheet(
    "Cost by Warehouse", [3, 34, 13, 6, 7, 11, 11, 13, 13, 12, 11, 11, 11, 11], STEEL
)
r = title(
    ws,
    2,
    "Cost by Warehouse",
    "Every warehouse that metered credits in the window. 'Idle' is metered compute that "
    "could not be attributed to any query: the warehouse was running with nothing to do.",
)
r = header(
    ws,
    r,
    [
        "",
        "Warehouse",
        "Size",
        "Min cl.",
        "Max cl.",
        "Auto-suspend (s)",
        "Statement timeout",
        f"Compute credits ({D.DAYS}d)",
        f"Cost ({D.DAYS}d)",
        "% of compute",
        "Idle credits",
        "Idle %",
        "Workloads",
        "Distinct owners",
    ],
)
first = r
for i, w in enumerate(D.WAREHOUSES):
    (
        nm,
        size,
        mn,
        mx,
        asus,
        tmo,
        tver,
        ctot,
        ccomp,
        ccloud,
        catt,
        cqas,
        idle,
        idlep,
        wl,
        ow,
    ) = w
    fills = {}
    if idlep is not None and idlep >= 40:
        fills[12] = fill_red_s
    elif idlep is not None and idlep >= 25:
        fills[12] = fill_amber_s
    ws.cell(r, 2, nm).font = BODY_B
    ws.cell(r, 3, size).font = BODY
    ws.cell(r, 3).alignment = CTR
    ws.cell(r, 4, mn if mn else None).font = BODY
    ws.cell(r, 4).alignment = CTR
    ws.cell(r, 5, mx if mx else None).font = BODY
    ws.cell(r, 5).alignment = CTR
    ws.cell(r, 6, asus if asus else None).font = BODY
    ws.cell(r, 6).alignment = CTR
    tmo_txt = (f"{tmo:g} h" + ("" if tver else " (est)")) if tmo else "default"
    ws.cell(r, 7, tmo_txt).font = BODY
    ws.cell(r, 7).alignment = CTR
    ws.cell(r, 8, ccomp).number_format = NUM1
    ws.cell(r, 9, f"=H{r}*{RATE}").number_format = MONEY
    ws.cell(
        r, 10, f"=H{r}/SUM($H${first}:$H${first + len(D.WAREHOUSES) - 1})"
    ).number_format = PCT
    ws.cell(r, 11, idle).number_format = NUM1
    ws.cell(r, 12, f'=IF(H{r}=0,"",K{r}/H{r})').number_format = PCT
    ws.cell(r, 13, wl).number_format = NUM
    ws.cell(r, 14, ow).number_format = NUM
    for cc in range(2, 15):
        cell = ws.cell(r, cc)
        cell.border = box
        cell.font = BODY_B if cc == 2 else BODY
        if i % 2:
            cell.fill = fill_band
        if cc in fills:
            cell.fill = fills[cc]
    r += 1

WH_FIRST, WH_LAST, WH_TOTAL_ROW = first, r - 1, r
ws.cell(r, 2, "TOTAL").font = BODY_B
ws.cell(r, 8, f"=SUM(H{first}:H{r - 1})").number_format = NUM1
ws.cell(r, 9, f"=SUM(I{first}:I{r - 1})").number_format = MONEY
ws.cell(r, 10, 1).number_format = PCT
ws.cell(r, 11, f"=SUM(K{first}:K{r - 1})").number_format = NUM1
ws.cell(r, 12, f"=K{r}/H{r}").number_format = PCT
for cc in range(2, 15):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
r += 2

r = note(
    ws,
    r,
    "Credits shown are compute credits only, which is what the invoice bills as "
    f"WAREHOUSE_METERING. Cloud-services credits ({sum(w[9] for w in D.WAREHOUSES):,.0f} "
    "across all warehouses) are almost entirely absorbed by Snowflake's 10% daily free "
    "allowance and appear on the Full Bill tab as just "
    f"${_BILL_COST.get('CLOUD_SERVICES', 0):,.0f}. The {D.DAYS}-day total here "
    f"({sum(w[8] for w in D.WAREHOUSES):,.0f} credits) sits "
    f"{abs(sum(w[8] for w in D.WAREHOUSES) / D.METERED_CREDITS - 1):.1%} below the "
    f"invoiced {D.METERED_CREDITS:,.0f} because this view buckets by rolling hour "
    "while the invoice buckets by calendar day.",
    span=14,
)
r = note(ws, r, D.NOTE_WAREHOUSE_CONFIG, span=14)
r = note(
    ws,
    r,
    f"The {len(_ESPRESSO_PREFIXED)} _ESPRESSO_AI_* warehouses, plus ESPRESSO_AI_WH, "
    f"carry {sum(w[8] for w in _ESPRESSO):,.0f} compute credits between them and "
    "belong to the Espresso.ai query-routing vendor. Espresso re-attributes credits "
    "back to the intended warehouse in its own mirror tables, so their raw figures "
    "here are directionally useful but not the final attribution.",
    span=14,
)

# =====================================================================
# 5b. WAREHOUSE SENSITIVITY
# =====================================================================
ws = sheet(
    "Warehouse Sensitivity",
    [3, 30, 11, 8, 9, 10, 11, 11, 11, 15, 12, 11, 10, 54],
    STEEL,
)
r = title(
    ws,
    2,
    "Warehouse Sensitivity to Caps and Limits",
    "How exposed each warehouse is if a binding credit quota or resource limit were applied. "
    "Ranked by 21-day credits. This tab describes exposure; it does not propose quota levels.",
)

r = note(
    ws,
    r,
    "IMPORTANT: Faire has no formal P0/P1/P2 register for data pipelines. Checked "
    f"{D.GENERATED_ON} against airflow/include/config/default_args.py (owner, pillar and pod "
    "only), airflow/ci_tests/ownership/ (attribution only) and Notion, where a unified "
    "criticality definition is still an open action item. The tiers below are "
    "ASSIGNED BY THIS ANALYSIS using the rule stated at the foot of the tab. Treat "
    "them as a starting point for a conversation with each owner, not as a lookup.",
    span=14,
)
r += 1

r = header(
    ws,
    r,
    [
        "",
        "Warehouse",
        "Warehouse tier",
        "Cap verdict",
        "In announced scope",
        "Size",
        "Statement timeout",
        f"Credits ({D.DAYS}d)",
        f"Cost ({D.DAYS}d)",
        "Workloads",
        "P0 / P1 / P2",
        "Critical credits",
        "Non-prod share",
        "Assessment",
    ],
)
first = r
for i, c in enumerate(D.CAP_SENSITIVITY):
    (
        nm,
        announced,
        tier,
        verdict,
        size,
        tmo,
        credits,
        wl,
        p0,
        p1,
        p2,
        crit,
        p2cr,
        txt,
    ) = c
    ws.cell(r, 2, nm).font = BODY_B
    tc = ws.cell(r, 3, tier)
    tc.alignment = CTR
    tc.font = Font(
        name=F,
        size=10,
        bold=True,
        color={"P0": RED_TX, "P1": AMBER_TX, "P2": GREEN_TX}[tier],
    )
    tc.fill = PatternFill(
        "solid", fgColor={"P0": RED_SOFT, "P1": AMBER_SOFT, "P2": GREEN_SOFT}[tier]
    )
    vc = ws.cell(r, 4, verdict)
    vc.alignment = CTR
    vc.font = Font(
        name=F, size=10, bold=True, color=RED_TX if verdict == "PROTECT" else GREEN_TX
    )
    vc.fill = PatternFill(
        "solid", fgColor=RED_SOFT if verdict == "PROTECT" else GREEN_SOFT
    )
    ws.cell(r, 5, "YES" if announced else "no").alignment = CTR
    ws.cell(r, 6, size).alignment = CTR
    ws.cell(r, 7, (f"{tmo:g} h" if tmo else "default")).alignment = CTR
    ws.cell(r, 8, credits).number_format = NUM
    ws.cell(r, 9, f"=H{r}*{RATE}").number_format = MONEY
    ws.cell(r, 10, wl).number_format = NUM
    ws.cell(r, 11, f"{p0} / {p1} / {p2}").alignment = CTR
    ws.cell(r, 12, crit).number_format = NUM
    sh = ws.cell(r, 13, f'=IF(H{r}=0,"",1-L{r}/H{r})')
    sh.number_format = PCT
    ratio = 1 - (crit / credits if credits else 0)
    sh.fill = (
        fill_green_s if ratio >= 0.5 else (fill_amber_s if ratio >= 0.2 else fill_red_s)
    )
    ac = ws.cell(r, 14, txt)
    ac.font = SMALL
    ac.alignment = WRAP
    for cc in range(2, 15):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 3, 4, 14):
            cell.font = BODY
        if i % 2 and cc not in (3, 4, 13):
            cell.fill = fill_band
    ws.row_dimensions[r].height = 74
    r += 1

ws.cell(r, 2, "TOTAL").font = BODY_B
ws.cell(r, 8, f"=SUM(H{first}:H{r - 1})").number_format = NUM
ws.cell(r, 9, f"=SUM(I{first}:I{r - 1})").number_format = MONEY
ws.cell(r, 10, f"=SUM(J{first}:J{r - 1})").number_format = NUM
ws.cell(r, 12, f"=SUM(L{first}:L{r - 1})").number_format = NUM
ws.cell(r, 13, f"=1-L{r}/H{r}").number_format = PCT
for cc in range(2, 15):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
r += 2

r = band(ws, r, "  Reading the verdict", 14)
r += 1
verd = [
    (
        "CAP",
        "A binding quota is defensible. Either nothing on the warehouse serves production, or "
        "the non-production share is large enough that a ceiling has somewhere to bite before "
        "it reaches critical work.",
        GREEN_SOFT,
        GREEN_TX,
    ),
    (
        "PROTECT",
        "Do not place a binding quota here. Either the warehouse carries the canonical "
        "data layer or feature serving, or its critical work is so dominant that any "
        "ceiling low enough to matter would hit production first.",
        RED_SOFT,
        RED_TX,
    ),
]
for lbl, txt, fl, tx in verd:
    c = ws.cell(r, 2, lbl)
    c.font = Font(name=F, size=10, bold=True, color=tx)
    c.fill = PatternFill("solid", fgColor=fl)
    c.alignment = CTR
    c.border = box
    b = ws.cell(r, 3, txt)
    b.font = BODY
    b.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=14)
    for cc in range(3, 15):
        ws.cell(r, cc).border = box
    ws.row_dimensions[r].height = 30
    r += 1
r += 1

r = band(ws, r, "  Context: what enforcement has actually been attempted", 14)
r += 1
for i, (h, t) in enumerate(D.ENFORCEMENT_CONTEXT):
    ws.cell(r, 2, h).font = BODY_B
    ws.cell(r, 2).alignment = WRAP
    ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=3)
    c = ws.cell(r, 4, t)
    c.font = BODY
    c.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=4, end_row=r, end_column=14)
    for cc in range(2, 15):
        ws.cell(r, cc).border = box
        if i % 2:
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 40
    r += 1
r += 1

r = band(ws, r, "  How a workload was assigned a tier", 14)
r += 1
rules = [
    (
        "P0",
        "Name starts with canonical_ or prv_discovery_, or contains offline_feature_generator, "
        "or ends in compute_offline_features, or is retailer_ltv_low_latency. These are the "
        "canonical data layer, offline feature serving, and live bidding signals: work whose "
        "failure is felt outside the data team.",
        RED_SOFT,
        RED_TX,
    ),
    (
        "P1",
        "Everything not caught by the other two rules. Scheduled production ETL: it should run, "
        "and someone notices when it does not, but a single delayed run does not break a "
        "customer-facing surface.",
        AMBER_SOFT,
        AMBER_TX,
    ),
    (
        "P2",
        "Name contains backfill, benchmark, scratch or sandbox; is ad-hoc; is a dated one-off "
        "such as _jul_2026; or is untagged work from a Mode service account or a named person. "
        "Non-production by construction.",
        GREEN_SOFT,
        GREEN_TX,
    ),
]
for lbl, txt, fl, tx in rules:
    c = ws.cell(r, 2, lbl)
    c.font = Font(name=F, size=10, bold=True, color=tx)
    c.fill = PatternFill("solid", fgColor=fl)
    c.alignment = CTR
    c.border = box
    b = ws.cell(r, 3, txt)
    b.font = BODY
    b.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=14)
    for cc in range(3, 15):
        ws.cell(r, cc).border = box
    ws.row_dimensions[r].height = 40
    r += 1
r += 1
r = note(
    ws,
    r,
    "Known weaknesses in this classification, stated so nobody over-trusts it. "
    "It reads intent from naming conventions, so a badly named production DAG is "
    "mis-tiered. It cannot see downstream fan-out, so a small pipeline that many "
    "dashboards depend on looks unimportant. It counts distinct workloads, not runs, "
    "so a warehouse with one enormous P2 job and two tiny P0 jobs looks more critical "
    "than it is; the credit columns are the corrective for that. The real machine-"
    "readable signal that does exist is airflow/dags/sla_monitoring/config.py, which "
    "carries declared SLAs for roughly 120 DAGs and would be the right basis for a "
    "second pass.",
    span=14,
)

# =====================================================================
# 6. IDLE ANALYSIS
# =====================================================================
ws = sheet("Idle Analysis", [3, 36, 13, 13, 13, 12, 14, 50], STEEL)
r = title(
    ws,
    2,
    "Idle Compute",
    "Credits we were metered for that no query consumed. This is the gap between what the "
    "warehouse clock billed and what Snowflake could attribute to actual work.",
)

r = band(ws, r, "  The account-level gap", 8)
r += 1
# Every figure here derives from the Cost by Warehouse table so the tab cannot
# drift from the finding that sends readers to it. Idle is the sum of the
# per-warehouse idle column; attributable is metered minus that.
_IDLE_SUM = f"SUM('Cost by Warehouse'!K{WH_FIRST}:K{WH_LAST})"
gap = [
    (
        "Compute credits metered across all warehouses",
        f"='Cost by Warehouse'!H{WH_TOTAL_ROW}",
        NUM1,
    ),
    ("Compute credits attributable to a query", f"=C{r}-C{r + 2}", NUM1),
    ("Unattributed (idle)", f"={_IDLE_SUM}", NUM1),
]
gstart = r
for i, (lbl, v, fmt) in enumerate(gap):
    ws.cell(r, 2, lbl).font = BODY_B if i == 2 else BODY
    ws.cell(r, 3, v).number_format = fmt
    ws.cell(r, 4, f"=C{r}*{RATE}").number_format = MONEY
    ws.cell(r, 5, f"=D{r}/{DAYS_C}*365").number_format = MONEY
    for cc in range(2, 6):
        ws.cell(r, cc).border = box
        if i == 2:
            ws.cell(r, cc).fill = fill_amber_s
            ws.cell(r, cc).font = BODY_B
    r += 1
ws.cell(gstart - 1, 3, "Credits").font = HDR
ws.cell(gstart - 1, 4, f"Cost ({D.DAYS}d)").font = HDR
ws.cell(gstart - 1, 5, "Annualised").font = HDR
for cc in range(2, 6):
    ws.cell(gstart - 1, cc).fill = fill_navy
    ws.cell(gstart - 1, cc).border = box
    ws.cell(gstart - 1, cc).alignment = CTR
r += 1

r = band(ws, r, "  Warehouses idling above 25%, worst first", 8)
r += 1
r = header(
    ws,
    r,
    [
        "",
        "Warehouse",
        "Idle credits",
        f"Idle cost ({D.DAYS}d)",
        "Idle %",
        "Auto-suspend (s)",
        "Total credits",
        "Read",
    ],
)
idle_rows = sorted(
    [w for w in D.WAREHOUSES if w[13] is not None and w[13] >= 25], key=lambda x: -x[13]
)
reads = D.IDLE_READS
first = r
for i, w in enumerate(idle_rows):
    nm, size, mn, mx, asus, tmo, tver, ctot = (
        w[0],
        w[1],
        w[2],
        w[3],
        w[4],
        w[5],
        w[6],
        w[7],
    )
    idle, idlep = w[12], w[13]
    ws.cell(r, 2, nm).font = BODY_B
    ws.cell(r, 3, idle).number_format = NUM1
    ws.cell(r, 4, f"=C{r}*{RATE}").number_format = MONEY
    pc = ws.cell(r, 5, idlep / 100)
    pc.number_format = PCT
    pc.fill = fill_red_s if idlep >= 50 else fill_amber_s
    ws.cell(r, 6, asus).alignment = CTR
    ws.cell(r, 7, ctot).number_format = NUM1
    rc = ws.cell(r, 8, reads.get(nm, ""))
    rc.font = SMALL
    rc.alignment = WRAP
    for cc in range(2, 9):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc != 2:
            cell.font = BODY if cc != 8 else SMALL
        if i % 2 and cc != 5:
            cell.fill = fill_band
    ws.row_dimensions[r].height = 24
    r += 1
ws.cell(r, 2, "Subtotal, these warehouses").font = BODY_B
ws.cell(r, 3, f"=SUM(C{first}:C{r - 1})").number_format = NUM1
ws.cell(r, 4, f"=SUM(D{first}:D{r - 1})").number_format = MONEY
for cc in range(2, 9):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
r += 2

r = band(ws, r, "  Largest idle in absolute terms", 8)
r += 1
r = header(
    ws,
    r,
    [
        "",
        "Warehouse",
        "Idle credits",
        f"Idle cost ({D.DAYS}d)",
        "Idle %",
        "Size",
        "Total credits",
        "Read",
    ],
)
abs_rows = sorted(D.WAREHOUSES, key=lambda x: -(x[12] or 0))[:10]
for i, w in enumerate(abs_rows):
    ws.cell(r, 2, w[0]).font = BODY_B
    ws.cell(r, 3, w[12]).number_format = NUM1
    ws.cell(r, 4, f"=C{r}*{RATE}").number_format = MONEY
    ws.cell(r, 5, (w[13] / 100) if w[13] is not None else None).number_format = PCT
    ws.cell(r, 6, w[1]).alignment = CTR
    ws.cell(r, 7, w[7]).number_format = NUM1
    ws.cell(
        r,
        8,
        (
            "Low idle % but large absolute spend. Small percentage gains still pay."
            if (w[13] or 0) < 10
            else ""
        ),
    ).font = SMALL
    ws.cell(r, 8).alignment = WRAP
    for cc in range(2, 9):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc != 2:
            cell.font = BODY if cc != 8 else SMALL
        if i % 2:
            cell.fill = fill_band
    r += 1
r += 1
r = note(
    ws,
    r,
    "Method: idle credits = credits_used_compute from WAREHOUSE_METERING_HISTORY minus "
    "credits_attributed_compute from QUERY_ATTRIBUTION_HISTORY, floored at zero. "
    "This captures warehouse-clock time with no query running, which includes the "
    "auto-suspend tail after the last query finishes. It is not a perfect measure of "
    "waste: some tail is unavoidable and some is the price of avoiding cold starts.",
    span=8,
)

# =====================================================================
# 7. COST BY OWNER
# =====================================================================
ws = sheet("Cost by Owner", [3, 26, 13, 13, 11, 13, 10, 18, 22, 26], STEEL)
r = title(
    ws,
    2,
    "Cost by Owner",
    "Who the spend belongs to. Owner comes from the Airflow query tag; where there is no "
    "tag we fall back to the Snowflake user. Top 40 shown.",
)
r = header(
    ws,
    r,
    [
        "",
        "Owner",
        f"Credits ({D.DAYS}d)",
        f"Cost ({D.DAYS}d)",
        "% of attributed",
        "Annualised",
        "Queries",
        "Distinct workloads",
        "Type",
        "Team",
    ],
)
first = r
for i, (owner, cr, q, dags, typ, team, src) in enumerate(D.OWNERS):
    fills = {}
    if typ == "Untagged":
        fills[2] = fill_amber_s
    if "Duplicate" in src:
        fills[2] = fill_red_s
    ws.cell(r, 2, owner).font = BODY_B
    ws.cell(r, 3, cr).number_format = NUM1
    ws.cell(r, 4, f"=C{r}*{RATE}").number_format = MONEY
    ws.cell(r, 5, f"=C{r}/{D.ATTRIB_TOTAL_CREDITS}").number_format = PCT
    ws.cell(r, 6, f"=D{r}/{DAYS_C}*365").number_format = MONEY
    ws.cell(r, 7, q).number_format = NUM
    ws.cell(r, 8, dags).number_format = NUM
    ws.cell(r, 9, typ).font = BODY
    ws.cell(r, 10, team if team else "not determined").font = BODY if team else SMALL_I
    for cc in range(2, 11):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc != 2:
            cell.font = BODY
        if i % 2:
            cell.fill = fill_band
        if cc in fills:
            cell.fill = fills[cc]
    r += 1
ws.cell(r, 2, "Top 40 subtotal").font = BODY_B
ws.cell(r, 3, f"=SUM(C{first}:C{r - 1})").number_format = NUM1
ws.cell(r, 4, f"=SUM(D{first}:D{r - 1})").number_format = MONEY
ws.cell(r, 5, f"=C{r}/{D.ATTRIB_TOTAL_CREDITS}").number_format = PCT
ws.cell(r, 7, f"=SUM(G{first}:G{r - 1})").number_format = NUM
for cc in range(2, 11):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
r += 2
r = note(ws, r, D.NOTE_OWNER_TAGS, span=10)

# =====================================================================
# 8. COST BY WORKLOAD
# =====================================================================
ws = sheet("Cost by Workload", [3, 52, 24, 28, 13, 13, 11, 13, 15], STEEL)
r = title(
    ws,
    2,
    "Cost by Workload (Airflow DAG)",
    "Ranked by Snowflake's own per-query credit attribution. 'Credits per 1k queries' "
    "separates heavy-per-query pipelines from high-volume-cheap ones.",
)
r = header(
    ws,
    r,
    [
        "",
        "Workload / DAG",
        "Owner",
        "Primary warehouse",
        f"Credits ({D.DAYS}d)",
        f"Cost ({D.DAYS}d)",
        "% of attributed",
        "Queries",
        "Credits / 1k queries",
    ],
)
first = r
for i, (dag, owner, wh, cr, q) in enumerate(D.DAGS):
    ws.cell(r, 2, dag).font = BODY_B
    ws.cell(r, 3, owner).font = BODY
    ws.cell(r, 4, wh).font = BODY
    ws.cell(r, 5, cr).number_format = NUM1
    ws.cell(r, 6, f"=E{r}*{RATE}").number_format = MONEY
    ws.cell(r, 7, f"=E{r}/{D.ATTRIB_TOTAL_CREDITS}").number_format = PCT
    ws.cell(r, 8, q).number_format = NUM
    ws.cell(r, 9, f'=IF(H{r}=0,"",E{r}/H{r}*1000)').number_format = NUM1
    for cc in range(2, 10):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc != 2:
            cell.font = BODY
        if i % 2:
            cell.fill = fill_band
    if i == 0:
        for cc in range(2, 10):
            ws.cell(r, cc).fill = fill_red_s
    r += 1
ws.cell(r, 2, "Top 40 subtotal").font = BODY_B
ws.cell(r, 5, f"=SUM(E{first}:E{r - 1})").number_format = NUM1
ws.cell(r, 6, f"=SUM(F{first}:F{r - 1})").number_format = MONEY
ws.cell(r, 7, f"=E{r}/{D.ATTRIB_TOTAL_CREDITS}").number_format = PCT
ws.cell(r, 8, f"=SUM(H{first}:H{r - 1})").number_format = NUM
for cc in range(2, 10):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
r += 2
r = note(
    ws,
    r,
    "The red row is the account's single largest cost item. At "
    f"{D.DAGS[0][3] / D.DAGS[0][4] * 1000:,.0f} credits per 1,000 queries it is "
    f"{(D.DAGS[0][3] / D.DAGS[0][4]) / (D.DAGS[1][3] / D.DAGS[1][4]):,.0f}x the "
    "cost-per-query of the workload immediately below it, on "
    f"{D.DAGS[1][4] / D.DAGS[0][4]:,.0f}x fewer queries. That ratio is what makes it "
    "a query shape problem rather than a volume problem. See the Disk Spill tab.",
    span=9,
)
r = note(
    ws,
    r,
    "Rows labelled '<no DAG tag>' are service accounts that do not set an Airflow tag "
    "(Mode, Eppo, Looker, Fivetran, plus untagged Airflow work). They are real spend, "
    "just not attributable to a pipeline.",
    span=9,
)

# =====================================================================
# 9. QUERY PATTERNS
# =====================================================================
ws = sheet("Query Patterns", [3, 12, 22, 52, 26, 11, 13, 13, 14], STEEL)
r = title(
    ws,
    2,
    "Most Expensive Query Patterns",
    "Grouped by query_parameterized_hash, so one fix benefits every execution of that "
    "query shape. Note the shape of this list: the expensive queries run rarely.",
)
r = header(
    ws,
    r,
    [
        "",
        "Hash",
        "Owner",
        "Workload",
        "Warehouse",
        f"Runs ({D.DAYS}d)",
        "Credits",
        f"Cost ({D.DAYS}d)",
        "Cost per run",
    ],
)
first = r
for i, (h, owner, dag, wh, runs, cr) in enumerate(D.HASHES):
    ws.cell(r, 2, h).font = Font(name="Courier New", size=9)
    ws.cell(r, 3, owner).font = BODY
    ws.cell(r, 4, dag).font = BODY
    ws.cell(r, 5, wh).font = BODY
    ws.cell(r, 6, runs).number_format = NUM
    ws.cell(r, 7, cr).number_format = NUM1
    ws.cell(r, 8, f"=G{r}*{RATE}").number_format = MONEY
    cpr = ws.cell(r, 9, f"=H{r}/F{r}")
    cpr.number_format = MONEY2
    if cr / max(runs, 1) > 50:
        cpr.fill = fill_red_s
    elif cr / max(runs, 1) > 10:
        cpr.fill = fill_amber_s
    for cc in range(2, 10):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2,):
            cell.font = BODY
        if i % 2 and cc != 9:
            cell.fill = fill_band
    r += 1
r += 1
r = note(
    ws,
    r,
    "Two different populations live in this table, and only one of them is a problem. "
    "Red and amber cells are expensive-per-run queries that run a handful of times: the "
    "eight regular_and_prefixed_offline_feature_generator entries each run once and cost "
    "$200 to $280. Those are query-shape problems and each is worth opening. The rows "
    "with hundreds of thousands of runs at a fraction of a cent each are "
    "high-volume-cheap, where total cost rather than cost per run is what matters; "
    "none is currently large enough to act on.",
    span=9,
)

# =====================================================================
# 10. DISK SPILL
# =====================================================================
ws = sheet("Disk Spill", [3, 44, 24, 26, 14, 14, 14, 13, 40], STEEL)
r = title(
    ws,
    2,
    "Disk Spill",
    "When a query needs more memory than the warehouse has, Snowflake writes the overflow "
    "to disk. That is compute spent moving data rather than producing results. High spill "
    "relative to data scanned is the clearest signal of a badly shaped query.",
)
r = note(
    ws,
    r,
    f"Sample window: {_SPILL_DAYS} day(s), not {D.DAYS}. QUERY_HISTORY at {D.DAYS} days "
    "does not complete on the X-Small reporting warehouse. Ratios are stable across the "
    f"sample; absolute volumes are roughly {_SPILL_DAYS}/{D.DAYS} of a full window.",
    span=9,
)
r += 1

r = band(ws, r, "  Spill by warehouse", 9)
r += 1
r = header(
    ws,
    r,
    [
        "",
        "Warehouse",
        "Scanned (TB)",
        "Local spill (TB)",
        "Remote spill (TB)",
        "Spill : scan",
        "",
        "",
        "Read",
    ],
)
sw_reads = D.SPILL_WH_READS
for i, (wh, scan, local, remote) in enumerate(D.SPILL_WH):
    ws.cell(r, 2, wh).font = BODY_B
    ws.cell(r, 3, scan).number_format = NUM1
    ws.cell(r, 4, local).number_format = NUM1
    ws.cell(r, 5, remote).number_format = NUM1
    rc = ws.cell(r, 6, f"=D{r}/C{r}")
    rc.number_format = PCT
    ratio = local / scan if scan else 0
    if ratio >= 1.0:
        rc.fill = fill_red_s
    elif ratio >= 0.5:
        rc.fill = fill_amber_s
    else:
        rc.fill = fill_green_s
    tc = ws.cell(r, 9, sw_reads.get(wh, ""))
    tc.font = SMALL
    tc.alignment = WRAP
    for cc in range(2, 10):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 9):
            cell.font = BODY
        if i % 2 and cc != 6:
            cell.fill = fill_band
    ws.row_dimensions[r].height = 22
    r += 1
r += 1

r = band(ws, r, "  Spill by workload, the actual culprits", 9)
r += 1
r = header(
    ws,
    r,
    [
        "",
        "Workload / DAG",
        "Owner",
        "Warehouse",
        "Local spill (TB)",
        "Scanned (TB)",
        "Spill : scan",
        "Queries",
        "Read",
    ],
)
for i, (dag, owner, wh, spill, scan, q) in enumerate(D.SPILL_DAG):
    ws.cell(r, 2, dag).font = BODY_B
    ws.cell(r, 3, owner).font = BODY
    ws.cell(r, 4, wh).font = BODY
    ws.cell(r, 5, spill).number_format = NUM1
    ws.cell(r, 6, scan).number_format = NUM1
    rc = ws.cell(r, 7, f"=E{r}/F{r}")
    rc.number_format = MULT
    ratio = spill / scan if scan else 0
    if ratio >= 3:
        rc.fill = fill_red_s
    elif ratio >= 1:
        rc.fill = fill_amber_s
    ws.cell(r, 8, q).number_format = NUM
    if i == 0:
        tc = ws.cell(
            r,
            9,
            f"{spill / scan if scan else 0:,.1f}x more spill than scan across "
            f"{q:,.0f} queries. This one row is Recommendation {D.RECOMMENDATIONS[0][0]}.",
        )
        tc.font = Font(name=F, size=9, bold=True, color=RED_TX)
        tc.alignment = WRAP
    for cc in range(2, 10):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 9):
            cell.font = BODY
        if i % 2 and cc != 7:
            cell.fill = fill_band
        if i == 0 and cc != 7:
            cell.fill = fill_red_s
    ws.row_dimensions[r].height = 22
    r += 1
r += 1

r = band(ws, r, "  Why regular_and_prefixed_offline_feature_generator spills", 9)
r += 1
expl = D.SPILL_EXPLAINER
for line in expl:
    c = ws.cell(r, 2, "•  " + line)
    c.font = BODY
    c.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=9)
    ws.row_dimensions[r].height = 28
    r += 1

# =====================================================================
# 11. STORAGE
# =====================================================================
ws = sheet("Storage", [3, 32, 15, 15, 15, 14, 14, 62], STEEL)
r = title(
    ws,
    2,
    "Storage",
    f"${_STORAGE_COST:,.0f} over {D.DAYS} days, {_STORAGE_SHARE:.1%} of the bill. "
    f"Snapshot taken {D.WINDOW_END}. "
    "Fail-safe is Snowflake's 7-day disaster-recovery copy of permanent tables; transient "
    "tables have none.",
)
r = header(
    ws,
    r,
    [
        "",
        "Database",
        "Active (TB)",
        "Fail-safe (TB)",
        "Fail-safe ratio",
        "% of stored bytes",
        f"Est. cost ({D.DAYS}d)",
        "Notes",
    ],
)
first = r
tot_active = sum(x[1] for x in D.STORAGE_DB)
for i, (db, active, fs, nt) in enumerate(D.STORAGE_DB):
    ws.cell(r, 2, db).font = BODY_B
    ws.cell(r, 3, active).number_format = NUM1
    ws.cell(r, 4, fs).number_format = NUM1
    rc = ws.cell(r, 5, f'=IF(C{r}=0,"",D{r}/C{r})')
    rc.number_format = PCT
    if active > 0 and fs / active > 0.5:
        rc.fill = fill_red_s
    elif active > 0 and fs / active > 0.15:
        rc.fill = fill_amber_s
    _last_db = first + len(D.STORAGE_DB) - 1
    ws.cell(
        r,
        6,
        f"=(C{r}+D{r})/(SUM($C${first}:$C${_last_db})+SUM($D${first}:$D${_last_db}))",
    ).number_format = PCT
    ws.cell(r, 7, f"=(C{r}+D{r})*{STORAGE_RATE_C}/30*{DAYS_C}").number_format = MONEY
    nc = ws.cell(r, 8, nt)
    nc.font = SMALL
    nc.alignment = WRAP
    for cc in range(2, 9):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 8):
            cell.font = BODY
        if i % 2 and cc != 5:
            cell.fill = fill_band
    ws.row_dimensions[r].height = 30 if nt else 15
    r += 1
ws.cell(r, 2, "TOTAL").font = BODY_B
ws.cell(r, 3, f"=SUM(C{first}:C{r - 1})").number_format = NUM1
ws.cell(r, 4, f"=SUM(D{first}:D{r - 1})").number_format = NUM1
ws.cell(r, 5, f"=D{r}/C{r}").number_format = PCT
ws.cell(r, 6, f"=SUM(F{first}:F{r - 1})").number_format = PCT
ws.cell(r, 7, f"=SUM(G{first}:G{r - 1})").number_format = MONEY
for cc in range(2, 9):
    ws.cell(r, cc).font = BODY_B
    ws.cell(r, cc).fill = fill_amber_s
    ws.cell(r, cc).border = box
r += 2

r = band(ws, r, "  Where the opportunity is", 8)
r += 1
sto = D.STORAGE_BLOCKS
for h, t, colour in sto:
    ws.cell(r, 2, h).font = BODY_B
    ws.cell(r, 2).fill = PatternFill("solid", fgColor=sev(colour))
    ws.cell(r, 2).alignment = WRAP_C
    ws.cell(r, 2).border = box
    c = ws.cell(r, 3, t)
    c.font = BODY
    c.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=3, end_row=r, end_column=8)
    for cc in range(3, 9):
        ws.cell(r, cc).border = box
        ws.cell(r, cc).fill = PatternFill("solid", fgColor=sev(colour, soft=True))
    ws.row_dimensions[r].height = 44
    r += 1
r += 1
r = note(
    ws,
    r,
    f"Cost per database is estimated by applying the derived ${D.STORAGE_RATE:,.2f} "
    "per TB-month rate "
    "to active plus fail-safe bytes. Snowflake does not bill storage per database, so "
    "this is an allocation, not an invoice line. The database totals also exclude "
    f"stage and time-travel bytes. The allocation sums to ${_STORAGE_ALLOC:,.0f}, "
    f"{abs(_STORAGE_ALLOC / _STORAGE_COST - 1):.1%} "
    f"{'above' if _STORAGE_ALLOC > _STORAGE_COST else 'below'} the invoiced "
    f"${_STORAGE_COST:,.0f}, because the table is a single day's snapshot applied "
    "across the window while the invoice averages daily balances.",
    span=8,
)

# =====================================================================
# 12. RELIABILITY
# =====================================================================
ws = sheet("Reliability", [3, 32, 15, 15, 13, 13, 14, 13, 13, 44], STEEL)
r = title(
    ws,
    2,
    "Reliability",
    "Failed and long-running queries. Failures still burn compute up to the moment they "
    "die, so a high failure rate is both a cost problem and a reliability problem. "
    f"Sample window: {_RELIABILITY_DAYS} days.",
)
r = header(
    ws,
    r,
    [
        "",
        "Warehouse",
        f"Queries ({_RELIABILITY_DAYS}d)",
        "Failed",
        "Failure rate",
        "Timed out",
        "Longest query (h)",
        "Over 1h",
        "Over 4h",
        "Read",
    ],
)
rel_reads = D.RELIABILITY_READS
for i, (wh, tot, failed, timed, longest, o1, o4) in enumerate(D.RELIABILITY):
    ws.cell(r, 2, wh).font = BODY_B
    ws.cell(r, 3, tot).number_format = NUM
    ws.cell(r, 4, failed).number_format = NUM
    fr = ws.cell(r, 5, f"=D{r}/C{r}")
    fr.number_format = PCT
    rate = failed / tot
    if rate >= 0.10:
        fr.fill = fill_red_s
    elif rate >= 0.05:
        fr.fill = fill_amber_s
    else:
        fr.fill = fill_green_s
    ws.cell(r, 6, timed).number_format = NUM
    ws.cell(r, 7, longest).number_format = NUM1
    ws.cell(r, 8, o1).number_format = NUM
    ws.cell(r, 9, o4).number_format = NUM
    tc = ws.cell(r, 10, rel_reads.get(wh, ""))
    tc.font = SMALL
    tc.alignment = WRAP
    for cc in range(2, 11):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 10):
            cell.font = BODY
        if i % 2 and cc != 5:
            cell.fill = fill_band
    ws.row_dimensions[r].height = 24
    r += 1
r += 1
r = note(ws, r, D.NOTE_RELIABILITY_TIMEOUTS, span=10)
r = note(ws, r, D.NOTE_RELIABILITY_ANOMALY, span=10)

# =====================================================================
# 13. GROWTH WATCH
# =====================================================================
ws = sheet("Growth Watch", [3, 36, 14, 14, 14, 13, 13, 14, 40], STEEL)
r = title(
    ws,
    2,
    "Growth Watch",
    "Week-over-week credit movement across the three weeks in the window. Week 1 is the "
    "oldest. The test we apply: more than 30% growth sustained across two consecutive weeks.",
)

r = band(ws, r, "  Warehouses", 9)
r += 1
r = header(
    ws,
    r,
    [
        "",
        "Warehouse",
        "Week 1",
        "Week 2",
        "Week 3",
        "W1 to W2",
        "W2 to W3",
        "Net change",
        "Read",
    ],
)
gw_reads = D.GROWTH_WH_READS
for i, (wh, w1, w2, w3) in enumerate(D.GROWTH_WH):
    ws.cell(r, 2, wh).font = BODY_B
    ws.cell(r, 3, w1).number_format = NUM1
    ws.cell(r, 4, w2).number_format = NUM1
    ws.cell(r, 5, w3).number_format = NUM1
    g1 = ws.cell(r, 6, f'=IF(C{r}=0,"",D{r}/C{r}-1)')
    g1.number_format = PCT
    g2 = ws.cell(r, 7, f'=IF(D{r}=0,"",E{r}/D{r}-1)')
    g2.number_format = PCT
    for cell, val, prev in ((g1, w2, w1), (g2, w3, w2)):
        ch = (val / prev - 1) if prev else 0
        if ch >= 0.30:
            cell.fill = fill_amber_s
        elif ch <= -0.30:
            cell.fill = fill_green_s
    ws.cell(r, 8, f'=IF(C{r}=0,"",E{r}/C{r}-1)').number_format = PCT
    tc = ws.cell(r, 9, gw_reads.get(wh, ""))
    tc.font = SMALL
    tc.alignment = WRAP
    for cc in range(2, 10):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 9):
            cell.font = BODY
        if i % 2 and cc not in (6, 7):
            cell.fill = fill_band
    r += 1
r += 1
c = ws.cell(r, 2, D.GROWTH_WH_VERDICT)
c.font = Font(name=F, size=10, bold=True, color=GREEN_TX)
c.alignment = WRAP
ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=9)
for cc in range(2, 10):
    ws.cell(r, cc).fill = fill_green_s
    ws.cell(r, cc).border = box
ws.row_dimensions[r].height = 20
r += 2

r = band(ws, r, "  Owners", 9)
r += 1
r = header(
    ws,
    r,
    [
        "",
        "Owner",
        "Week 1",
        "Week 2",
        "Week 3",
        "W1 to W2",
        "W2 to W3",
        "Net change",
        "Read",
    ],
)
go_reads = D.GROWTH_OWNER_READS
for i, (owner, w1, w2, w3) in enumerate(D.GROWTH_OWNER):
    flagged = owner == D.GROWTH_FLAGGED_OWNER
    ws.cell(r, 2, owner).font = BODY_B
    ws.cell(r, 3, w1).number_format = NUM
    ws.cell(r, 4, w2).number_format = NUM
    ws.cell(r, 5, w3).number_format = NUM
    g1 = ws.cell(r, 6, f'=IF(C{r}=0,"",D{r}/C{r}-1)')
    g1.number_format = PCT
    g2 = ws.cell(r, 7, f'=IF(D{r}=0,"",E{r}/D{r}-1)')
    g2.number_format = PCT
    for cell, val, prev in ((g1, w2, w1), (g2, w3, w2)):
        ch = (val / prev - 1) if prev else 0
        if ch >= 0.30:
            cell.fill = fill_amber_s
        elif ch <= -0.30:
            cell.fill = fill_green_s
    ws.cell(r, 8, f'=IF(C{r}=0,"",E{r}/C{r}-1)').number_format = PCT
    tc = ws.cell(r, 9, go_reads.get(owner, ""))
    tc.font = Font(name=F, size=9, bold=True, color=RED_TX) if flagged else SMALL
    tc.alignment = WRAP
    for cc in range(2, 10):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 9):
            cell.font = BODY
        if flagged and cc not in (6, 7):
            cell.fill = fill_red_s
        elif i % 2 and cc not in (6, 7):
            cell.fill = fill_band
    r += 1
r += 2

# The drill-down exists only for an entity that tripped the sustained-growth
# test. When nothing did, rendering the heading and an empty header row leaves
# an orphan table that reads as missing data rather than as no finding.
if D.SAMIR_DETAIL:
    r = band(ws, r, D.GROWTH_FLAG_HEADING, 9)
    r += 1
    c = ws.cell(r, 2, D.GROWTH_FLAG_EXPLAINER)
    c.font = BODY
    c.alignment = WRAP
    ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=9)
    ws.row_dimensions[r].height = 42
    for cc in range(2, 10):
        ws.cell(r, cc).border = box
    r += 2

    r = header(
        ws,
        r,
        [
            "",
            "Pipeline",
            "Warehouse",
            "Week 1",
            "Week 2",
            "Week 3",
            "Net change",
            "Pattern",
            "",
        ],
    )
for i, (dag, wh, w1, w2, w3, pattern) in enumerate(D.SAMIR_DETAIL):
    ws.cell(r, 2, dag).font = BODY_B
    ws.cell(r, 3, wh).font = BODY
    ws.cell(r, 4, w1).number_format = NUM
    ws.cell(r, 5, w2).number_format = NUM
    ws.cell(r, 6, w3).number_format = NUM
    ws.cell(r, 7, f'=IF(D{r}=0,"new",F{r}/D{r}-1)').number_format = PCT
    pc = ws.cell(r, 8, pattern)
    pc.font = BODY_B if "BACKFILL" in pattern else BODY
    if "BACKFILL" in pattern:
        pc.fill = fill_amber_s
    for cc in range(2, 9):
        cell = ws.cell(r, cc)
        cell.border = box
        if cc not in (2, 8):
            cell.font = BODY
        if i % 2 and cc != 8:
            cell.fill = fill_band
    r += 1
r += 1
if D.SAMIR_DETAIL:
    r = note(
        ws,
        r,
        "Action: none now. Re-check in two weeks. If the backfill DAGs have completed "
        "and credits have not fallen back toward the week-1 level, that is a different "
        "conversation and worth modelling properly.",
        span=9,
    )

# =====================================================================
# 14. METHOD
# =====================================================================
ws = sheet("Method", [3, 34, 22, 70], STEEL)
r = title(
    ws,
    2,
    "Method, Sources and Caveats",
    "Everything needed to reproduce or challenge the numbers in this workbook.",
)

r = band(ws, r, "  Parameters used by every calculation", 4)
r += 1
params = [
    (
        "Compute credit rate ($/credit)",
        D.CREDIT_RATE,
        "Derived: warehouse metering dollars / warehouse metering credits, from the invoice view. "
        + D.NOTE_CREDIT_RATE_SOURCE,
    ),
    (
        "Storage rate ($/TB-month)",
        D.STORAGE_RATE,
        "Derived: storage dollars / storage TB-months. Matches the contracted $15.34.",
    ),
    ("Days in window", D.DAYS, f"{D.WINDOW_START} through {D.WINDOW_END} inclusive."),
]
pr = r
ws.cell(r - 1, 2, "Parameter").font = HDR
ws.cell(r - 1, 3, "Value").font = HDR
ws.cell(r - 1, 4, "Where it comes from").font = HDR
for cc in range(2, 5):
    ws.cell(r - 1, cc).fill = fill_navy
    ws.cell(r - 1, cc).border = box
    ws.cell(r - 1, cc).alignment = CTR
for i, (lbl, val, src) in enumerate(params):
    ws.cell(r, 2, lbl).font = BODY_B
    vc = ws.cell(r, 3, val)
    vc.font = Font(name=F, size=11, bold=True, color="1F4E79")
    vc.fill = PatternFill("solid", fgColor="E8EEF4")
    vc.number_format = MONEY2 if i < 2 else NUM
    vc.alignment = CTR
    sc = ws.cell(r, 4, src)
    sc.font = SMALL
    sc.alignment = WRAP
    for cc in range(2, 5):
        ws.cell(r, cc).border = box
    ws.row_dimensions[r].height = 30
    r += 1
r = note(
    ws,
    r,
    "Blue text on a pale blue fill marks an input cell. Change the credit rate here and every "
    "cost column in the workbook recalculates.",
    span=4,
)
r += 1

r = band(ws, r, "  Source tables", 4)
r += 1
srcs = [
    (
        "SNOWFLAKE.ORGANIZATION_USAGE.USAGE_IN_CURRENCY_DAILY",
        "Full Bill",
        "The authoritative billing view: real invoiced dollars per service type per day. Everything "
        "on the Full Bill tab comes from here and nothing else.",
    ),
    (
        "SNOWFLAKE.ACCOUNT_USAGE.WAREHOUSE_METERING_HISTORY",
        "Cost by Warehouse, Idle, Growth Watch",
        "Credits metered per warehouse per hour, split into compute and cloud services. This is the "
        "denominator for idle.",
    ),
    (
        "SNOWFLAKE.ACCOUNT_USAGE.QUERY_ATTRIBUTION_HISTORY",
        "Owner, Workload, Query Patterns, Idle",
        "Snowflake's own per-query credit attribution. Preferred over estimating from execution time "
        "because it accounts for concurrency. The numerator for idle.",
    ),
    (
        "SNOWFLAKE.ACCOUNT_USAGE.QUERY_HISTORY",
        "Disk Spill, Reliability",
        "Per-query execution detail including bytes scanned, bytes spilled, status and error code.",
    ),
    (
        "SNOWFLAKE.ACCOUNT_USAGE.DATABASE_STORAGE_USAGE_HISTORY",
        "Storage",
        "Daily active and fail-safe bytes per database. Latest snapshot used.",
    ),
    (
        "SHOW WAREHOUSES / SHOW PARAMETERS",
        "Cost by Warehouse, Warehouse Sensitivity",
        "Live configuration: size, cluster counts, auto-suspend, statement timeout.",
    ),
]
ws.cell(r - 1, 2, "Table").font = HDR
ws.cell(r - 1, 3, "Feeds which tabs").font = HDR
ws.cell(r - 1, 4, "Why we use it").font = HDR
for cc in range(2, 5):
    ws.cell(r - 1, cc).fill = fill_navy
    ws.cell(r - 1, cc).border = box
    ws.cell(r - 1, cc).alignment = CTR
for i, (t, tabs, why) in enumerate(srcs):
    ws.cell(r, 2, t).font = Font(name="Courier New", size=8)
    ws.cell(r, 2).alignment = WRAP
    ws.cell(r, 3, tabs).font = BODY
    ws.cell(r, 3).alignment = WRAP
    ws.cell(r, 4, why).font = SMALL
    ws.cell(r, 4).alignment = WRAP
    for cc in range(2, 5):
        ws.cell(r, cc).border = box
        if i % 2:
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 36
    r += 1
r += 1

r = band(ws, r, "  Caveats. Read these before quoting a number.", 4)
r += 1
caveats = D.CAVEATS
ws.cell(r - 1, 2, "Caveat").font = HDR
ws.cell(r - 1, 3, "").font = HDR
ws.cell(r - 1, 4, "Detail").font = HDR
for cc in range(2, 5):
    ws.cell(r - 1, cc).fill = fill_navy
    ws.cell(r - 1, cc).border = box
    ws.cell(r - 1, cc).alignment = CTR
for i, (h, t) in enumerate(caveats):
    ws.cell(r, 2, h).font = BODY_B
    ws.cell(r, 2).alignment = WRAP
    ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=3)
    c = ws.cell(r, 4, t)
    c.font = BODY
    c.alignment = WRAP
    for cc in range(2, 5):
        ws.cell(r, cc).border = box
        if i % 2:
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 52
    r += 1
r += 1

r = band(ws, r, "  Related material", 4)
r += 1
rel = D.RELATED
for i, (h, t) in enumerate(rel):
    ws.cell(r, 2, h).font = BODY_B
    ws.cell(r, 2).alignment = WRAP
    ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=3)
    c = ws.cell(r, 4, t)
    c.font = SMALL
    c.alignment = WRAP
    for cc in range(2, 5):
        ws.cell(r, cc).border = box
        if i % 2:
            ws.cell(r, cc).fill = fill_band
    ws.row_dimensions[r].height = 26
    r += 1
r += 1
ws.cell(
    r,
    2,
    f"Workbook generated {D.GENERATED_ON} from live Snowflake data. Regenerate by "
    f"re-running the analysis against a fresh {D.DAYS}-day window.",
).font = SMALL_I
ws.merge_cells(start_row=r, start_column=2, end_row=r, end_column=4)

_SUM_RANGE = re.compile(r"SUM\((?:'?([^'!)]+)'?!)?([A-Z]+)(\d+):([A-Z]+)(\d+)\)")


def audit_sum_ranges(workbook):
    """Fail the build if any SUM range swallows a row labelled TOTAL.

    This is the one error the reconciliation checks cannot see: they validate
    data.py, not the formulas written over it. A range that includes its own
    total row doubles the figure, recalculates cleanly, and looks plausible.
    It has happened twice, both times because a hardcoded row number outlived
    a change in how many rows the data actually has.
    """
    bad = []
    for name in workbook.sheetnames:
        src = workbook[name]
        for row in src.iter_rows():
            for cell in row:
                if not isinstance(cell.value, str) or "SUM(" not in cell.value:
                    continue
                for m in _SUM_RANGE.finditer(cell.value):
                    target = workbook[m.group(1) or name]
                    for rr in range(int(m.group(3)), int(m.group(5)) + 1):
                        label = target.cell(row=rr, column=2).value
                        if isinstance(label, str) and label.strip().upper().startswith(
                            "TOTAL"
                        ):
                            bad.append(
                                f"  {name}!{cell.coordinate}: {cell.value}\n"
                                f"    includes {m.group(1) or name} row {rr} "
                                f"labelled {label!r}"
                            )
    if bad:
        raise SystemExit(
            "ABORT: %d SUM range(s) include their own total row, which doubles "
            "the figure:\n%s" % (len(bad), "\n".join(bad))
        )


audit_sum_ranges(wb)
wb.save(OUT)
print("saved", OUT)
