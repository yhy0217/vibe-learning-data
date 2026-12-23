#!/usr/bin/env python3
"""Load VERBATIM flagged data questions into Snowflake (one row per question).

Source of truth, exactly like render_report.py:
  - manifest.jsonl           -> session_id -> human_prompts (verbatim, in order)
  - <month>_classified.json  -> sessions[].data_questions[].{idx, paraphrase, question_type}

One output row per flagged data question. `question_text` is human_prompts[idx]
word-for-word (never transcribed by the agent) with secrets redacted, and only
when the prompt was asked under data-agent-ask; otherwise it is NULL and the row
keeps its metadata (paraphrase, question_type, session, timestamps). Rows whose
idx is missing or out of range are skipped and reported on stderr (never
silently emitted).

By DEFAULT this executes directly against Snowflake via snowflake-connector-python
using PARAMETERIZED binds (no SQL string escaping, so verbatim text — quotes,
newlines, embedded SQL — round-trips exactly). It stages rows into a temp table and
MERGEs on question_hash, so re-runs are idempotent (no duplicates). Run it with the
connector available, e.g.:

  uv run --with snowflake-connector-python python push_to_snowflake.py --all

Connection: resolved from snowflake-connector-python's standard config
(~/.snowflake/connections.toml or SNOWFLAKE_* env vars). Pass --connection NAME to
pick one explicitly; otherwise it tries the default, then the sole configured one.
Auth is set up via `datacli snowflake auth`.

The Snowflake load is OPTIONAL and fail-soft: if the connector is missing, auth isn't
set up, or the role lacks write access, it does NOT raise — it prints `mode: skipped`
with a reason, writes a self-contained full-verbatim MERGE to `push.sql` (`sql_fallback`)
for a maintainer with access to run, and exits 0. So the broader skill run (report +
Notion) is never blocked.

Use --print-sql to skip Snowflake entirely and just write a chunked MERGE .sql file
(for execution via the Snowflake MCP, or to hand to a maintainer).

Target table (created automatically if missing):
  analytics._temp.data_questions_extract_from_ai_logs
"""

from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import sys
from pathlib import Path
from typing import Any, Optional

sys.path.insert(0, str(Path(__file__).resolve().parent))
from index_session_logs import prompt_idx_valid, redact, shareable_prompt  # noqa: E402

OUTPUT_DIR = Path("/tmp/data-questions-extract-from-ai-logs")
TABLE = "analytics._temp.data_questions_extract_from_ai_logs"
CHUNK = 200

COLUMNS = [
    "question_hash",
    "question_text",
    "question_type",
    "paraphrase",
    "session_topic",
    "session_id",
    "source",
    "project",
    "session_kind",
    "user_email",
    "asked_at",
    "month",
]

CREATE_DDL = f"""
create table if not exists {TABLE} (
    question_hash varchar, question_text varchar, question_type varchar, paraphrase varchar
  , session_topic varchar, session_id varchar, source varchar, project varchar, session_kind varchar
  , user_email varchar, asked_at timestamp_ntz, month varchar
  , loaded_at timestamp_ntz default current_timestamp()
)
"""


def load_manifest(path: Path) -> dict[str, dict[str, Any]]:
    by_id: dict[str, dict[str, Any]] = {}
    with path.open(encoding="utf-8") as fh:
        for line in fh:
            if line.strip():
                row = json.loads(line)
                by_id[row["session_id"]] = row
    return by_id


def scrub(s: Optional[str]) -> Optional[str]:
    return redact(s)[0] if s else s


def lit(s: Optional[str]) -> str:
    if s is None:
        return "null"
    return "'" + str(s).replace("'", "''") + "'"


def collect_rows(
    classified: dict[str, Any], manifest: dict[str, dict[str, Any]], user_email: str
) -> tuple[list[dict[str, Any]], int]:
    rows: list[dict[str, Any]] = []
    skipped = 0
    for sess in classified.get("sessions", []):
        dqs = sess.get("data_questions") or []
        if not dqs:
            continue
        sid = sess["session_id"]
        m = manifest.get(sid)
        if "eval_harness" in (sess.get("session_kind"), (m or {}).get("session_kind")):
            continue
        for dq in dqs:
            idx = dq.get("idx")
            if not prompt_idx_valid(m, idx):
                skipped += 1
                print(
                    f"  ⚠️ skip {sid} idx={idx} (missing/out of range)", file=sys.stderr
                )
                continue
            q = shareable_prompt(m, idx)
            key = q if q is not None else f"idx={idx}"
            h = hashlib.sha256(f"{sid}|{key}".encode("utf-8")).hexdigest()[:32]
            rows.append(
                {
                    "question_hash": h,
                    "question_text": q,
                    "question_type": dq.get("question_type"),
                    "paraphrase": scrub(dq.get("paraphrase")),
                    "session_topic": scrub(sess.get("session_about")),
                    "session_id": sid,
                    "source": (m or {}).get("source"),
                    "project": (m or {}).get("project"),
                    "session_kind": sess.get("session_kind")
                    or (m or {}).get("session_kind"),
                    "user_email": user_email,
                    "asked_at": (m or {}).get("timestamp"),
                    "month": classified.get("month") or (m or {}).get("month"),
                }
            )
    return rows, skipped


def merge_sql(rows: list[dict[str, Any]]) -> str:
    """One MERGE per CHUNK rows; dedup by question_hash. Used only by --print-sql."""
    stmts: list[str] = []
    cols = ", ".join(COLUMNS)
    set_cols = ", ".join(f"{c} = s.{c}" for c in COLUMNS)
    ins_cols = ", ".join(f"s.{c}" for c in COLUMNS)
    for start in range(0, len(rows), CHUNK):
        chunk = rows[start : start + CHUNK]
        values = ",\n    ".join(
            "("
            + ", ".join(
                f"{lit(r[c])}::timestamp_ntz" if c == "asked_at" else lit(r[c])
                for c in COLUMNS
            )
            + ")"
            for r in chunk
        )
        stmts.append(
            f"merge into {TABLE} as t\n"
            f"using (\n  select * from values\n    {values}\n"
            f"  as v({cols})\n) as s\n"
            f"on t.question_hash = s.question_hash\n"
            f"when matched then update set {set_cols}\n"
            f"when not matched then insert ({cols}) values ({ins_cols});"
        )
    return "\n\n".join(stmts)


def connect_snowflake(name: Optional[str]):
    """Resolve a connection from snowflake-connector-python's standard config."""
    try:
        import snowflake.connector  # noqa: F401
    except ModuleNotFoundError as e:
        raise RuntimeError(
            "snowflake-connector-python not available — re-run with "
            "`uv run --with snowflake-connector-python python push_to_snowflake.py ...`"
        ) from e
    import snowflake.connector

    attempts: list[dict[str, Any]] = []
    if name:
        attempts.append({"connection_name": name})
    attempts += [{"connection_name": "default"}, {}]
    last: Optional[Exception] = None
    for kw in attempts:
        try:
            return snowflake.connector.connect(**kw)
        except Exception as e:  # noqa: BLE001
            last = e
    # fall back to the sole connection in connections.toml
    try:
        import tomllib

        cfg = Path.home() / ".snowflake" / "connections.toml"
        if cfg.exists():
            for n in tomllib.loads(cfg.read_text()):
                try:
                    return snowflake.connector.connect(connection_name=n)
                except Exception as e:  # noqa: BLE001
                    last = e
    except Exception as e:  # noqa: BLE001
        last = e
    raise RuntimeError(f"could not connect to Snowflake: {last}")


def load_via_connector(rows: list[dict[str, Any]], connection: Optional[str]) -> int:
    """Idempotent parameterized load: delete this batch's hashes, then insert.

    Uses DELETE + INSERT (not a staging MERGE) so it works under a read/write role
    that lacks CREATE TABLE on the target schema. Parameterized binds mean verbatim
    text never needs escaping; the ISO `asked_at` string is auto-cast to
    timestamp_ntz on insert.
    """
    conn = connect_snowflake(connection)
    collist = ", ".join(COLUMNS)
    placeholders = ", ".join(["%s"] * len(COLUMNS))
    tuples = [tuple(r[c] for c in COLUMNS) for r in rows]
    hashes = [r["question_hash"] for r in rows]
    cur = conn.cursor()
    try:
        # Create the table if we're allowed to; otherwise assume it exists.
        try:
            cur.execute(CREATE_DDL)
        except (
            Exception
        ):  # noqa: BLE001 — role may lack CREATE TABLE; table is pre-made
            cur.execute(f"select 1 from {TABLE} limit 1")  # verify it exists/readable
        # Idempotent: drop existing rows for these hashes, then re-insert.
        for i in range(0, len(hashes), 1000):
            batch = hashes[i : i + 1000]
            ph = ", ".join(["%s"] * len(batch))
            cur.execute(f"delete from {TABLE} where question_hash in ({ph})", batch)
        if tuples:
            cur.executemany(
                f"insert into {TABLE} ({collist}) values ({placeholders})", tuples
            )
        cur.execute(f"select count(*) from {TABLE}")
        return int(cur.fetchone()[0])
    finally:
        conn.close()


def git_email() -> str:
    try:
        return (
            subprocess.check_output(["git", "config", "user.email"], text=True).strip()
            or "unknown"
        )
    except Exception:
        return "unknown"


def main() -> int:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--month", help="YYYY-MM (single month's classified JSON)")
    g.add_argument(
        "--all", action="store_true", help="All <OUTPUT_DIR>/*_classified.json"
    )
    ap.add_argument("--manifest", type=Path, default=OUTPUT_DIR / "manifest.jsonl")
    ap.add_argument("--user-email", default=git_email())
    ap.add_argument("--connection", help="snowflake-connector-python connection name")
    ap.add_argument(
        "--print-sql",
        action="store_true",
        help="Don't touch Snowflake; write a chunked MERGE .sql file "
        "(for execution via the Snowflake MCP) instead.",
    )
    ap.add_argument(
        "--out",
        type=Path,
        default=OUTPUT_DIR / "push.sql",
        help="Output path for --print-sql.",
    )
    args = ap.parse_args()

    manifest = load_manifest(args.manifest)

    if args.all:
        classified_paths = sorted(OUTPUT_DIR.glob("*_classified.json"))
    else:
        classified_paths = [OUTPUT_DIR / f"{args.month}_classified.json"]

    all_rows: list[dict[str, Any]] = []
    total_skipped = 0
    for cp in classified_paths:
        if not cp.exists():
            print(f"  ⚠️ missing {cp}", file=sys.stderr)
            continue
        classified = json.loads(cp.read_text(encoding="utf-8"))
        rows, skipped = collect_rows(classified, manifest, args.user_email)
        all_rows.extend(rows)
        total_skipped += skipped

    # de-dup within this batch by question_hash (idempotent across re-runs too)
    seen: dict[str, dict[str, Any]] = {}
    for r in all_rows:
        seen[r["question_hash"]] = r
    deduped = list(seen.values())

    result: dict[str, Any] = {
        "classified_files": [p.name for p in classified_paths if p.exists()],
        "questions": len(deduped),
        "questions_with_text": sum(
            1 for r in deduped if r["question_text"] is not None
        ),
        "skipped_bad_idx": total_skipped,
        "table": TABLE,
    }
    if args.print_sql:
        args.out.write_text(
            merge_sql(deduped) + "\n" if deduped else "", encoding="utf-8"
        )
        result["sql"] = str(args.out)
        result["mode"] = "print-sql"
    else:
        # Snowflake load is OPTIONAL and best-effort: a runner without datacli
        # Snowflake auth (or without write access to the table) should not fail the
        # whole skill run. On any connector/permission error, skip cleanly, drop a
        # push.sql fallback for someone with access, and still exit 0.
        try:
            result["table_count_after"] = load_via_connector(deduped, args.connection)
            result["mode"] = "connector"
        except Exception as e:  # noqa: BLE001
            args.out.write_text(
                merge_sql(deduped) + "\n" if deduped else "", encoding="utf-8"
            )
            result["mode"] = "skipped"
            result["snowflake_skipped_reason"] = str(e)
            result["sql_fallback"] = str(args.out)
            print(
                "⏭️  Snowflake load skipped — "
                "report + Notion are unaffected. Reason:\n"
                f"   {e}\n"
                "   Fix: run `datacli snowflake auth` and ensure your role has "
                "INSERT/DELETE on the table, then re-run;\n"
                f"   or hand {args.out} to someone with write access "
                "(or run with --print-sql for the Snowflake MCP).",
                file=sys.stderr,
            )
    print(json.dumps(result, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
