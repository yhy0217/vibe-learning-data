#!/usr/bin/env python3
"""Render the final pull request comment for a completed run that Report did not finish.

Every completed pull request run ends with one final comment. Report posts it when it
returns `passed`. Otherwise Teardown runs this script, which renders the comment and
adds the footer. The agent then posts it as references/github-context.md says:

  <!-- agentic-testing-final run_id=<run_id> -->
  **Agentic testing** · ⏭️ Skipped at Plan · `<short source SHA>` · [View run](<run url>)
  No tests ran. Reason: <reason>

A stop after some scenarios finished says how many. It links the report when Report
published one before it failed (report_url), and otherwise says there is none:

  **Agentic testing** · 🛑 Stopped at Report (errored) · `<short source SHA>` · [View run](<run url>)
  2 of 3 scenarios ran; no report was published. Reason: <reason>

  2 of 3 scenarios ran; see the [report](<report url>). Reason: <reason>

The first line is an HTML comment that GitHub does not display: the agent looks for it
in the PR's comments before posting, so a retry never posts twice.

Everything the comment says comes from the `final_comment` entry the coordinator writes
in its coordination file, so no free text ever goes on a shell command line:

  "final_comment": {
    "stage": "Plan",            one of STAGES: the stage that stopped the run
    "result": "skipped",        one of RESULTS: that stage's result
    "reason": "...",            that stage's reason, any text
    "ran": 0, "planned": 0,     scenarios with an Execute result, and planned (optional)
    "run_url": "https://...",   the startup comment's run link (optional)
    "report_url": "https://...",  Report's report_url, when it published one (optional)
    "footer": "..."             the code-forge attribution footer (optional)
  }

The reason is joined onto one line and cut to render_comment.REASON_LIMIT characters.

It prints one JSON object, `{"posted": false, "body": ...}`, and makes no GitHub call.
--dry-run is accepted for older callers and changes nothing.

Exit codes:
  0  rendered
  2  BAD_INPUT: anything that went wrong, never a skip: a missing or malformed
     run.json or final_comment, or an unexpected error
  3  POST_NOTHING: the run has no PR, or it is a benchmark run

Usage: post_stop_comment.py <run.json> <coordination file> [--dry-run]
"""
import argparse
import json
import re
import sys
import traceback
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from render_comment import REASON_LIMIT, one_line  # noqa: E402

STAGES = ("Setup", "Plan", "Build", "Seed", "Critique", "Execute", "Report")
# The stage results in references/verdict-semantics.md that end a run without a report.
RESULTS = ("skipped", "blocked", "errored", "timeout")
MARKER = "<!-- agentic-testing-final run_id={run_id} -->"
# Not 2: argparse exits 2 on a usage error, and that must not read as "post nothing".
POST_NOTHING = 3
BAD_INPUT = 2
# An owner has no dots; a name may, but is never only dots ("." or "..").
REPOSITORY = re.compile(r"[A-Za-z0-9-]+/(?!\.+$)[A-Za-z0-9_.-]+")
SOURCE_SHA = re.compile(r"[0-9a-f]{7,40}")


def headline(stage, result):
    if result == "skipped":
        return f"⏭️ Skipped at {stage}"
    if result == "timeout":
        return f"⏱️ Timed out at {stage}"
    return f"🛑 Stopped at {stage} ({result})"


def short_reason(reason):
    reason = one_line(reason) or "No reason was recorded"
    if len(reason) > REASON_LIMIT:
        reason = reason[: REASON_LIMIT - 1].rstrip() + "…"
    return reason


def render(
    context, stage, result, reason, run_url=None, ran=0, planned=0, report_url=None
):
    header = (
        f"**Agentic testing** · {headline(stage, result)} · "
        f"`{context['source_sha'][:7]}`"
    )
    if run_url:
        header += f" · [View run]({run_url})"
    summary = f"{ran} of {planned} scenarios ran" if ran else "No tests ran"
    if report_url:
        summary += f"; see the [report]({report_url})."
    elif ran:
        summary += "; no report was published."
    else:
        summary += "."
    return (
        "\n".join(
            [
                MARKER.format(run_id=context["run_id"]),
                header,
                f"{summary} Reason: {short_reason(reason)}",
            ]
        )
        + "\n"
    )


def with_footer(body, footer):
    footer = (footer or "").strip()
    return f"{body}\n{footer}\n" if footer else body


def final_comment_problems(entry):
    if not isinstance(entry, dict):
        return ["the coordination file has no final_comment object"]
    problems = []
    if entry.get("stage") not in STAGES:
        problems.append(f"final_comment.stage must be one of {', '.join(STAGES)}")
    if entry.get("result") not in RESULTS:
        problems.append(f"final_comment.result must be one of {', '.join(RESULTS)}")
    if not isinstance(entry.get("reason"), str):
        problems.append("final_comment.reason must be text")
    ran, planned = entry.get("ran", 0), entry.get("planned", 0)
    if not all(isinstance(n, int) and not isinstance(n, bool) for n in (ran, planned)):
        problems.append("final_comment.ran and planned must be whole numbers")
    elif not 0 <= ran <= planned:
        problems.append("final_comment.ran must be between 0 and planned")
    for name in ("run_url", "report_url"):
        url = entry.get(name)
        if url is not None and not (
            isinstance(url, str) and url.startswith("https://")
        ):
            problems.append(f"final_comment.{name} must be an https URL")
    if not isinstance(entry.get("footer", ""), str):
        problems.append("final_comment.footer must be text")
    return problems


def main(argv=None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("run_json", type=Path)
    parser.add_argument("coordination_file", type=Path)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)

    try:
        context = json.loads(args.run_json.read_text())
    except (OSError, ValueError) as error:
        parser.error(f"cannot read run.json: {error}")
    if not isinstance(context, dict):
        parser.error("run.json must be a JSON object")
    if not context.get("PR"):
        print("not a pull request run: post nothing", file=sys.stderr)
        return POST_NOTHING
    if "benchmark_case_v3" in context:
        print("benchmark run: post nothing", file=sys.stderr)
        return POST_NOTHING
    if not REPOSITORY.fullmatch(str(context.get("repository") or "")):
        parser.error("run.json repository must be <owner>/<name>")
    if not str(context["PR"]).isdigit():
        parser.error("run.json PR must be a pull request number")
    if not isinstance(context.get("run_id"), str) or not context["run_id"].strip():
        parser.error("run.json has no run_id")
    if not SOURCE_SHA.fullmatch(str(context.get("source_sha") or "")):
        parser.error("run.json source_sha must be a commit SHA")
    try:
        coordination = json.loads(args.coordination_file.read_text())
    except (OSError, ValueError) as error:
        parser.error(f"cannot read the coordination file: {error}")
    entry = (
        coordination.get("final_comment") if isinstance(coordination, dict) else None
    )
    problems = final_comment_problems(entry)
    if problems:
        parser.error("; ".join(problems))

    body = render(
        context,
        entry["stage"],
        entry["result"],
        entry["reason"],
        entry.get("run_url"),
        entry.get("ran", 0),
        entry.get("planned", 0),
        entry.get("report_url"),
    )
    body = with_footer(body, entry.get("footer", ""))
    print(json.dumps({"posted": False, "body": body}))
    return 0


def entry(argv=None) -> int:
    """Run main so that a crash exits BAD_INPUT, never Python's 1."""
    try:
        return main(argv)
    except SystemExit:
        raise
    except Exception:  # noqa: BLE001 - any crash must exit BAD_INPUT, not Python's 1
        traceback.print_exc()
        return BAD_INPUT


if __name__ == "__main__":
    sys.exit(entry())
