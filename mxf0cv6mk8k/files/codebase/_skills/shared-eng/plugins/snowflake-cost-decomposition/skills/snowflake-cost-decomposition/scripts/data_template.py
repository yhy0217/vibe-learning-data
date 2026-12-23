# =====================================================================
# Snowflake Cost Review: input data
#
# Fill every structure below from the query results, then run:
#     python3 checks.py .            # reconcile before building
#     python3 build_workbook.py out.xlsx
#
# build_workbook.py runs checks.py itself and refuses to write if anything
# fails to reconcile. Do not loosen a check to make it pass; every one is an
# arithmetic identity that holds when the numbers are right.
#
# Each structure names the query in references/queries.sql that produces it.
# Tuple field order is load-bearing and is documented above each block.
# Two illustrative rows are shown per structure. Delete them.
# =====================================================================

WINDOW_START = "YYYY-MM-DD"  # first day of the window, inclusive
WINDOW_END = "YYYY-MM-DD"  # last day, inclusive
DAYS = 21  # must equal len(DAILY)

# Both rates are DERIVED from query 1, never hardcoded from the contract:
#   CREDIT_RATE  = WAREHOUSE_METERING cost / WAREHOUSE_METERING usage
#   STORAGE_RATE = STORAGE cost / STORAGE usage      (usage is in TB-months)
# checks.py fails the build if CREDIT_RATE disagrees with the invoice, and
# warns if it sits well above contract, which means the account is in overage.
CREDIT_RATE = 0.0
STORAGE_RATE = 0.0

# ---- Query 1. Full bill by service type -----------------------------
# (service_type, friendly name, cost, usage qty, unit, plain-English note)
# Order largest cost first. WAREHOUSE_METERING and STORAGE must be present.
BILL = [
    (
        "WAREHOUSE_METERING",
        "Virtual warehouse compute",
        0.0,
        0.0,
        "credits",
        "Query execution across all warehouses. Includes idle time.",
    ),
    ("STORAGE", "Storage", 0.0, 0.0, "TB-months", "Active plus fail-safe bytes."),
]

# ---- Query 2. Daily spend -------------------------------------------
# (date string, total cost that day). Must sum to the BILL total.
DAILY = [
    ("YYYY-MM-DD", 0),
    ("YYYY-MM-DD", 0),
]

# ---- Queries 3, 4, 5. Warehouses ------------------------------------
# (name, size, min_clusters, max_clusters, autosuspend_seconds, timeout_hours,
#  timeout_verified, credits_total, credits_compute, credits_cloud,
#  credits_attributed, credits_qas, idle_credits, idle_pct, workloads, owners)
#
# timeout_hours: None if not read. timeout_verified: False renders "(est)" —
# use it when the role lacks USAGE on the warehouse. Never guess a timeout.
# idle_credits must equal credits_compute - credits_attributed; checks.py
# enforces that identity per warehouse.
WAREHOUSES = [
    (
        "EXAMPLE_WH_LARGE",
        "Large",
        1,
        3,
        60,
        10.0,
        True,
        1000.0,
        980.0,
        20.0,
        900.0,
        0.0,
        80.0,
        8.2,
        42,
        11,
    ),
    (
        "EXAMPLE_WH_SMALL",
        "X-Small",
        1,
        1,
        60,
        None,
        False,
        50.0,
        45.0,
        5.0,
        30.0,
        0.0,
        15.0,
        33.3,
        3,
        2,
    ),
]

# ---- Query 7. Cost by owner (top 40) --------------------------------
# (owner, credits, queries, distinct_dags, type, team, team_source)
# type: "Person" | "Team channel" | "Service account" | "Untagged"
# team_source drives the footnote. Use "Repo team: tag" only when it really
# came from the ownership registry. "Duplicate of <other>" flags the same
# person appearing under two tag strings; flag, never silently merge.
OWNERS = [
    (
        "#example-team",
        500.0,
        10000,
        12,
        "Team channel",
        "Example Pod",
        "Slack channel tag",
    ),
    ("example.person", 250.0, 5000, 3, "Person", "", "Not determined"),
]

# ---- Query 8. Cost by workload (top 40) -----------------------------
# (dag, owner, primary_warehouse, credits, queries)
DAGS = [
    ("example_daily_etl", "#example-team", "EXAMPLE_WH_LARGE", 400.0, 2000),
    ("<no DAG tag>", "SERV_EXAMPLE", "EXAMPLE_WH_SMALL", 100.0, 50000),
]

# ---- Query 9. Most expensive query patterns (top 30) ----------------
# (hash_prefix, owner, dag, warehouse, runs, credits)
# Truncate the hash to 8 chars for readability.
HASHES = [
    ("a1b2c3d4", "#example-team", "example_daily_etl", "EXAMPLE_WH_LARGE", 21, 300.0),
    ("e5f6a7b8", "SERV_EXAMPLE", "(scheduled report)", "EXAMPLE_WH_SMALL", 5000, 40.0),
]

# Sample windows for the two tabs that cannot use the full window, because
# QUERY_HISTORY does not complete at 21 days on a small reporting warehouse.
# The renderer prints these on the affected tabs. Set them to what you actually
# ran, not to what you hoped to run.
SPILL_DAYS = 3
RELIABILITY_DAYS = 7

# ---- Query 11. Disk spill by warehouse ------------------------------
# (warehouse, scanned_tb, local_spill_tb, remote_spill_tb)
# NOTE the window: this is usually a 3-day sample, not the full window,
# because QUERY_HISTORY will not complete at 21 days on a small warehouse.
# Say so on the tab.
SPILL_WH = [
    ("EXAMPLE_WH_LARGE", 500.0, 250.0, 10.0),
    ("EXAMPLE_WH_SMALL", 50.0, 2.0, 0.0),
]

# ---- Query 12. Disk spill by workload -------------------------------
# (dag, owner, warehouse, local_spill_tb, scanned_tb, queries)
SPILL_DAG = [
    ("example_daily_etl", "#example-team", "EXAMPLE_WH_LARGE", 200.0, 20.0, 150),
    ("example_other_etl", "example.person", "EXAMPLE_WH_LARGE", 30.0, 60.0, 400),
]

# ---- Queries 10, 18, 19. Storage by database ------------------------
# (database, active_tb, failsafe_tb, note)
# Before writing a transient-conversion recommendation, run query 18 to check
# is_transient directly and query 19 for the 120-day trend. A falling fail-safe
# number does NOT mean a conversion happened.
STORAGE_DB = [
    ("EXAMPLE_ANALYTICS", 5000.0, 150.0, "Core warehouse. Most of all storage."),
    (
        "EXAMPLE_RAW",
        500.0,
        80.0,
        "Landing zone. Check is_transient before recommending.",
    ),
]

# ---- Query 13. Reliability ------------------------------------------
# (warehouse, total_queries, failed, timed_out, longest_hours, over_1h, over_4h)
# Usually a 7-day sample. Always compare failed against timed_out before
# recommending any timeout change.
RELIABILITY = [
    ("EXAMPLE_WH_LARGE", 1000000, 5000, 12, 9.5, 300, 20),
    ("EXAMPLE_WH_SMALL", 50000, 100, 0, 1.0, 5, 0),
]

# ---- Queries 14, 15. Week-over-week growth --------------------------
# (name, week1_oldest, week2, week3_latest). Exactly three values.
# checks.py flags anything above 30% growth for two consecutive weeks and
# reminds you it must be reported. Do not build cap modelling for it without
# asking the user first.
GROWTH_WH = [
    ("EXAMPLE_WH_LARGE", 300.0, 350.0, 350.0),
    ("EXAMPLE_WH_SMALL", 20.0, 15.0, 15.0),
]
GROWTH_OWNER = [
    ("#example-team", 180, 160, 160),
    ("example.person", 90, 80, 80),
]

# ---- Query 16. Growth drill-down ------------------------------------
# (dag, warehouse, week1, week2, week3, pattern)
# Populate ONLY for an entity that tripped the sustained-growth check.
# pattern is free text: mark backfills explicitly, they are self-limiting.
SAMIR_DETAIL = [
    ("example_pipeline", "EXAMPLE_WH_LARGE", 100, 100, 100, "Steady pipeline"),
    ("example_backfill", "EXAMPLE_WH_LARGE", 0, 50, 200, "BACKFILL - ramping"),
]

# ---- Query 6. Attribution coverage ----------------------------------
ATTRIB_TOTAL_ROWS = 0
ATTRIB_TOTAL_CREDITS = 0.0  # must be <= METERED_CREDITS
ATTRIB_UNTAGGED_ROWS = 0
ATTRIB_UNTAGGED_CREDITS = 0.0
METERED_CREDITS = 0.0  # WAREHOUSE_METERING usage from query 1

# ---- Query 17. Warehouse cap sensitivity ----------------------------
# (warehouse, in_announced_scope, warehouse_tier, verdict, size, timeout_hours,
#  credits, workloads, n_p0, n_p1, n_p2, critical_credits, p2_credits, assessment)
#
# READ FIRST: no formal P0/P1/P2 register exists at Faire. These tiers are
# ASSIGNED by the naming rule in references/analysis-rules.md and the tab says
# so. Re-verify each run that no register has appeared.
#
# checks.py enforces two identities: n_p0 + n_p1 + n_p2 == workloads, and
# critical_credits + p2_credits == credits.
#
# verdict: "CAP" if there is non-production headroom for a ceiling to bite into
# before it reaches critical work; "PROTECT" if there is not.
CAP_SENSITIVITY = [
    (
        "EXAMPLE_WH_LARGE",
        True,
        "P1",
        "CAP",
        "Large",
        10.0,
        1000,
        42,
        2,
        20,
        20,
        700,
        300,
        "Assessment in prose: what runs here, how concentrated it is, and what a "
        "ceiling would hit first. Name the largest workload and its share.",
    ),
    (
        "EXAMPLE_WH_SMALL",
        False,
        "P0",
        "PROTECT",
        "X-Small",
        6.0,
        50,
        3,
        3,
        0,
        0,
        50,
        0,
        "Why a cap here is all risk and no reward.",
    ),
]

# ---- Narrative. Not from a query; written from the enforcement history ----
# (heading, body). Covers what was announced, what is actually live in IaC,
# any objection on record, and what the tab does not attempt.
ENFORCEMENT_CONTEXT = [
    ("What was announced", "Scope, date and stated policy of any enforcement plan."),
    (
        "What is actually live",
        "What the resource monitors in Terraform really do today.",
    ),
    ("The objection on record", "Any documented pushback, and the response."),
    ("What this tab does and does not do", "Exposure, not proposed quota levels."),
]

# =====================================================================
# NARRATIVE. The judgement calls. Rewritten every run from that window's
# data; build_workbook.py is a pure renderer and holds none of it.
#
# Severity is a semantic token, never a colour: "high" | "watch" |
# "healthy" | "neutral". The renderer maps tokens to the palette.
# =====================================================================

GENERATED_ON = "YYYY-MM-DD"  # date the queries were run

# Executive Summary findings. (number, headline, body, severity)
# The headline MUST contain a number. Open problems only.
FINDINGS = [
    (
        "1",
        "One pipeline is N% of all attributed compute",
        "What it is, what it costs over the window, and the mechanism. Name it.",
        "high",
    ),
    (
        "2",
        "A second finding, also with a number in the headline",
        "Body text.",
        "watch",
    ),
]

# Executive Summary asks. (who, ask, value)
ASKS = [
    ("Owning team", "The single sentence version of the recommendation.", "~$Nk / yr"),
]

# Recommendations. (id, title, body, value, "LEVEL|why", effort, owner, severity)
# LEVEL is HIGH | MEDIUM | LOW | N/A and describes confidence in THE SAVING,
# not in the diagnosis. See references/analysis-rules.md.
RECOMMENDATIONS = [
    (
        "R1",
        "Imperative title",
        "What we found with numbers, then what to do about it.",
        "~$Nk / yr",
        "MEDIUM|Why this level and not another.",
        "High",
        "owning-team",
        "high",
    ),
]

# One-line reads keyed by row. Optional; omit a key to leave the cell blank.
IDLE_READS = {"EXAMPLE_WH_SMALL": "Why this warehouse idles."}
SPILL_WH_READS = {"EXAMPLE_WH_LARGE": "What the ratio means here."}
RELIABILITY_READS = {"EXAMPLE_WH_LARGE": "What the failure rate means here."}
GROWTH_WH_READS = {"EXAMPLE_WH_LARGE": "Why it moved."}
GROWTH_OWNER_READS = {"#example-team": "Why it moved."}

# Disk Spill: plain-language explanation of the top offender, one bullet each.
# End with the specific question to put to the owning team.
SPILL_EXPLAINER = [
    "What the query does and why it exceeds memory.",
    "What the fix is, structurally.",
    "The question for the owning team.",
]

# Storage framing blocks. (heading, body, severity)
STORAGE_BLOCKS = [
    ("The lever", "Where the remaining opportunity actually is.", "watch"),
]

# Recommendations tab scope note. Rewritten every run: it must describe THIS
# window's growth picture. Leaving a remembered one in place produces a note
# that cites a recommendation number that no longer exists.
SCOPE_NOTE = (
    "Whether anything crossed the sustained-growth bar this window, the closest "
    "cases with their numbers, and what this workbook deliberately excludes."
)

# Method tab. (heading, body)
CAVEATS = [
    ("Two different windows appear", "Which tabs use a shorter sample, and why."),
]
RELATED = [
    ("Doc or PR title", "One line on why it is relevant."),
]

# ---- Window-specific footnotes and banners ----
# Each names a warehouse, a person, or a number from THIS window. Rewrite every
# run. Set any to "" to omit that note.
NOTE_WAREHOUSE_CONFIG = (
    "Config read live on <date>; note any timeout marked (est) and why."
)
NOTE_OWNER_TAGS = (
    "Explain the red and amber fills, and name the authoritative ownership registry."
)
NOTE_RELIABILITY_TIMEOUTS = "Separate timeout failures from other failures explicitly."
NOTE_RELIABILITY_ANOMALY = "Any anomaly worth pre-empting a question about."
GROWTH_WH_VERDICT = (
    "Whether anything crossed the sustained-growth bar, with the closest case."
)

# Set GROWTH_FLAGGED_OWNER to "" if nothing crossed the threshold.
GROWTH_FLAGGED_OWNER = ""
GROWTH_FLAG_HEADING = "  The one flag: <owner>, and why it is / is not an alarm"
GROWTH_FLAG_EXPLAINER = (
    "The three weekly figures, both growth rates, and what is driving it."
)

# Contract terms. Change at renewal. The workbook always DERIVES its rates from
# the invoice view and uses these only to say whether the account is in overage.
NOTE_CONTRACT_RATES = "list rates effective <date> are $X per credit and $Y per TB-month; overage bills at ..."
NOTE_CREDIT_RATE_SOURCE = "Matches the contracted $X effective <date>."
