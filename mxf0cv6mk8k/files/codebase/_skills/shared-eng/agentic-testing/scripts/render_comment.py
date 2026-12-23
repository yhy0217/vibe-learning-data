#!/usr/bin/env python3
"""Render a run's pull request comment from its validated rows.

Every run posts the comment in this one shape, so a reader learns it once:

  **Agentic testing** · [Report](<report url>) · `<short PR head SHA>`
  <n> passed · <n> failed · <n> inconclusive · <n> blocked

  - ✅ [Passed] <scenario title>
  - 🚫 [Blocked] <scenario title> — <message>
  - ⚠️ [Inconclusive] <scenario title> — <message>
  - ❌ [Failed] <scenario title>
    - Confirmed defect, check <check_id>: <reason>
  - 🧪 [Invalid test] <scenario title> — <INVALID_TEST_NOTE>
    - Invalid check, check <check_id>: <reason>

  ❓ Question for the author: <claim> — <code_does>

  <!-- Report in S3, for readers without Faire SSO: <s3 folder>execution-report.html (screenshots and recordings are in the same folder) -->

Scenarios follow the plan's order, each marked with its report status's emoji and name
(render_report.report_status) and named by the same plain-English title as its report
card. The invalid test count shows only when it is not zero. A confirmed defect's or
invalid check's reason is copied word for word, joined onto one line. A blocked or
inconclusive scenario shows its own reason on one line, cut to REASON_LIMIT
characters; an inconclusive one without a reason gets INCONCLUSIVE_NOTE. A review with
no check id drops the ", check <check_id>" part. Each test_plan.json `discrepancies`
entry, from Plan or an execute Critique, is one question line after the list, its
`code_does` cut to REASON_LIMIT characters. Notes about the run, skill notes
included, belong in the report, not in the comment.

The last line is an HTML comment that GitHub does not display. It names the S3 object
behind a report link from publish_report.py, so an agent that cannot sign in to Faire
SSO can still read the report; any other report URL leaves the line out.

Usage: render_comment.py <plan_dir> --report-url <url> --sha <PR head SHA>
"""
import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from publish_report import REPORT_FILE, s3_folder_for  # noqa: E402
from render_report import (  # noqa: E402
    INVALID_TEST_NOTE,
    REVIEW_LABELS,
    humanize_title,
    report_status,
    report_totals,
)

STATUSES = ("passed", "failed", "invalid_test", "inconclusive", "blocked")
EMOJI = {
    "passed": "✅",
    "failed": "❌",
    "invalid_test": "🧪",
    "inconclusive": "⚠️",
    "blocked": "🚫",
}
LABEL = {
    "passed": "Passed",
    "failed": "Failed",
    "invalid_test": "Invalid test",
    "inconclusive": "Inconclusive",
    "blocked": "Blocked",
}
COUNT_LABEL = {"invalid_test": "invalid test"}
LISTED_REVIEWS = ("confirmed_defect", "invalid_check")
INCONCLUSIVE_NOTE = (
    "One or more checks could not be judged by the agent. "
    "Inspect the report to confirm the result."
)
REASON_LIMIT = 200
QUESTION = "❓ Question for the author:"
REASON_FIELD = {"blocked": "message", "inconclusive": "message"}


def one_line(text):
    return " ".join(str(text or "").split())


def cut(text):
    text = one_line(text)
    return (
        text if len(text) <= REASON_LIMIT else text[: REASON_LIMIT - 1].rstrip() + "…"
    )


def status_reason(status, row):
    reason = cut(row.get(REASON_FIELD.get(status, "")))
    if not reason and status == "inconclusive":
        return INCONCLUSIVE_NOTE
    if status == "invalid_test":
        return INVALID_TEST_NOTE
    return reason


def author_questions(plan):
    return [
        f"{QUESTION} {one_line(entry['claim'])} — {cut(entry['code_does'])}"
        for entry in plan.get("discrepancies") or []
        if isinstance(entry, dict)
        and one_line(entry.get("claim"))
        and one_line(entry.get("code_does"))
    ]


def check_label(review):
    return f", check {review['check_id']}" if review.get("check_id") else ""


def render(plan, run, report_url, sha):
    rows = {row.get("id"): row for row in run.get("scenarios") or []}
    counts = report_totals(run.get("scenarios") or [])
    lines = [
        f"**Agentic testing** · [Report]({report_url}) · `{sha[:7]}`",
        " · ".join(
            f"{counts.get(status, 0)} {COUNT_LABEL.get(status, status)}"
            for status in STATUSES
            if status != "invalid_test" or counts.get(status)
        ),
        "",
    ]
    for scenario in plan.get("scenarios") or []:
        sid = scenario["id"]
        row = rows.get(sid) or {}
        status = report_status(row)
        if status not in STATUSES:
            status = "blocked"
        title = humanize_title(scenario.get("title") or sid)
        line = f"- {EMOJI[status]} [{LABEL[status]}] {title}"
        reason = status_reason(status, row)
        lines.append(f"{line} — {reason}" if reason else line)
        if status in ("failed", "invalid_test"):
            lines += [
                f"  - {REVIEW_LABELS[review['classification']]}{check_label(review)}: "
                f"{one_line(review.get('reason'))}"
                for review in row.get("failure_reviews") or []
                if review.get("classification") in LISTED_REVIEWS
            ]
    questions = author_questions(plan)
    if questions:
        lines += ["", *questions]
    s3_folder = s3_folder_for(report_url)
    if s3_folder:
        lines += [
            "",
            f"<!-- Report in S3, for readers without Faire SSO: {s3_folder}{REPORT_FILE} "
            "(screenshots and recordings are in the same folder) -->",
        ]
    return "\n".join(lines) + "\n"


def render_plan_dir(plan_dir, report_url, sha):
    plan = json.loads((plan_dir / "test_plan.json").read_text())
    run = json.loads((plan_dir / "test_run.json").read_text())
    return render(plan, run, report_url, sha)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("plan_dir", type=Path)
    parser.add_argument("--report-url", required=True)
    parser.add_argument("--sha", required=True)
    args = parser.parse_args(argv)
    if not args.report_url.startswith("https://"):
        parser.error("--report-url must be the published https URL")
    if not re.fullmatch(r"[0-9a-f]{7,40}", args.sha):
        parser.error("--sha must be the PR head SHA")
    sys.stdout.write(render_plan_dir(args.plan_dir, args.report_url, args.sha))
    return 0


if __name__ == "__main__":
    sys.exit(main())
