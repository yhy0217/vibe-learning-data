#!/usr/bin/env python3
"""Publish a rendered agentic test report and print the URL it now lives at.

Uploads the report folder produced by render_report.py to the shared e2e bucket
and returns the link.

The whole folder travels together: execution-report.html references its screenshots by
relative path, so uploading the directory keeps those images resolvable through
the proxy without embedding anything.

Contents are not verified here — check_report.py is what confirms every cited
screenshot was copied. Run it first; this script only moves the folder.

Credentials are never handled here. The upload goes through handoff.py, which
uses whatever ambient AWS identity the machine has, so this succeeds wherever
that identity can write to the bucket. On failure the report stays on disk, so
nothing is lost.

With a run id (AGENTIC_TESTING_RUN_ID) the key is
test-artifacts/<pr>/<run_id>/results, where <pr> is the pull request number or, for a
feature run, its `feature-<slug>` subject, so the URL can be derived from the `run_id`
tag on the run's Datadog metrics; republishing the same run id replaces that report. Without one, each publish gets its own timestamped key.

Standard library only.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import uuid
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import handoff  # noqa: E402

BUCKET = "faire-us-east-1-tools2-e2e-data"
PROXY = "https://pr-bot.faire.team/s3/e2e"
KEY_PREFIX = "test-artifacts/{pr}/{segment}/results"
REPORT_FILE = "execution-report.html"
RUN_ID_PATTERN = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]*")


def s3_folder_for(report_url: str) -> str | None:
    """The S3 folder holding a report this script published, from the report's URL.

    The URL sits behind Faire SSO; the same files can be read from S3 with an AWS
    identity that can read the bucket. Any URL not under PROXY returns None.
    """
    prefix = f"{PROXY}/"
    if not report_url.startswith(prefix):
        return None
    key = report_url[len(prefix) :].rpartition("/")[0]
    return f"s3://{BUCKET}/{key}/" if key else None


def load_run(pr_dir: Path):
    path = pr_dir / "test_run.json"
    if not path.is_file():
        raise SystemExit(f"no test_run.json in {pr_dir}")
    return json.loads(path.read_text(encoding="utf-8"))


SUBJECT_PATTERN = re.compile(r"feature-[a-z0-9]+(?:-[a-z0-9]+)*")


def plan_subject(pr_dir: Path) -> str:
    """The subject test_plan.json carries, which Report Step 2 does not copy into test_run.json."""
    try:
        plan = json.loads((pr_dir / "test_plan.json").read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return ""
    return str(plan.get("subject") or "") if isinstance(plan, dict) else ""


def resolve_pr_number(pr_dir: Path, run_data) -> str:
    for candidate in (run_data.get("pr_number"), run_data.get("pr")):
        if candidate:
            return str(candidate)
    subject = str(run_data.get("subject") or plan_subject(pr_dir))
    if SUBJECT_PATTERN.fullmatch(subject):
        return subject
    match = re.search(r"PR_(\d+)", pr_dir.name)
    if match:
        return match.group(1)
    raise SystemExit(f"cannot tell which pull request or feature {pr_dir} belongs to")


def resolve_run_id():
    run_id = (os.environ.get("AGENTIC_TESTING_RUN_ID") or "").strip()
    if not run_id:
        return None
    if not RUN_ID_PATTERN.fullmatch(run_id):
        raise SystemExit(
            f"run id {run_id!r} may only contain letters, digits, '.', '_' and '-'"
        )
    return run_id


def main(argv=None):
    parser = argparse.ArgumentParser(description="Publish an agentic testing report.")
    parser.add_argument(
        "artifact_dir",
        help="tmp/agentic-testing/PR_<n> (or an absolute path to that directory)",
    )
    args = parser.parse_args(argv)

    pr_dir = Path(args.artifact_dir).expanduser().resolve()
    report_dir = pr_dir / "report"
    run_id = resolve_run_id()

    # Ask about the run before the report, so a directory that never executed is
    # told an earlier stage is unfinished rather than being sent to the renderer,
    # which would refuse for the same reason.
    run_data = load_run(pr_dir)
    if not (run_data.get("scenarios") or []):
        raise SystemExit("this run has no scenarios, so there is nothing worth linking")

    if not (report_dir / REPORT_FILE).is_file():
        raise SystemExit(
            f"no report to publish; run render_report.py on {pr_dir} first"
        )

    pr = resolve_pr_number(pr_dir, run_data)
    if run_id:
        segment = run_id
    else:
        # Seconds alone would let two publishes of the same report land on one key,
        # and the second would silently replace the first.
        stamp = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")
        segment = f"{stamp}-{uuid.uuid4().hex[:6]}"
    key = KEY_PREFIX.format(pr=pr, segment=segment)
    files = [path for path in report_dir.rglob("*") if path.is_file()]

    verdict = {
        "pr_number": pr,
        "url": f"{PROXY}/{key}/{REPORT_FILE}",
        "folder_url": f"{PROXY}/{key}/",
        "s3_folder": f"s3://{BUCKET}/{key}/",
        "key": key,
        "run_id": run_id,
        "files": len(files),
        "scenarios": len(run_data.get("scenarios") or []),
    }

    try:
        handoff.upload(
            f"s3://{BUCKET}/test-artifacts/{pr}/{segment}", "results", str(report_dir)
        )
    except SystemExit as error:
        sys.stderr.write(
            f"upload failed, report stayed local at {report_dir}\n{error}\n"
        )
        return 1

    json.dump(verdict, sys.stdout, indent=2)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
