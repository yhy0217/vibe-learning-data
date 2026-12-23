#!/usr/bin/env python3
"""Keep the passes Execute already proved when Critique makes it run again.

Usage:
  carry_passes.py --verdict-uri <critique/<id>_execute_critique_verdict.json> \
      --result-uri <execute/<id>/attempt-<n>/result.json> [--work-dir <dir>]

When this runs: Critique reviewed Execute's result and answered `patch_plan` with
`needs_reseed: false`, so only Execute reran, on the patched plan and the same seed.
Critique lists the passes worth keeping in `carried_passes`.

What it does, for each carried pass:
- Finds the rerun's `steps` row with the same `expected_result` text. Rows match by
  text because a patch can add or drop rows and shift positions. A text that appears
  twice carries nothing.
- Needs a saved frame and evidence with a timestamp, or carries nothing.
- Turns the row into `pass` only if the rerun left it `inconclusive`. A rerun `pass`
  or `fail` always wins, and a `blocked` rerun carries nothing.

Then it derives the status again (agentic-testing/references/verdict-semantics.md).
Execute's message is kept unless the status becomes `passed`, and gets one update:
"; update: check N passed", or "; update: checks 2, 4, 5 passed" for several rows,
N being the row's 1-based place in `steps`. The whole message is shortened with "…"
to stay within 120 characters.

Output: when a row changes, Execute's file is kept as `result.execute.json` and the
merged file is written as `result.json`, so Report reads it from the same prefix.
Prints `changed`, the carried rows and the slim status fields. Exits 1 when it cannot
merge, leaving the rerun's result as it was. Standard library only.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import tempfile
from pathlib import Path
from typing import Any, Callable

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_report  # noqa: E402
import handoff  # noqa: E402

FRAME_SUFFIX = ".frame.png"
FRAME_TIMESTAMP = re.compile(r"\bt=\d+(\.\d+)?s\b")
CARRY_FROM = ("failed", "inconclusive")
EXECUTE_COPY = "result.execute.json"
MESSAGE_LIMIT = 120

Download = Callable[[str, Path], None]
Upload = Callable[[str, str, Path], None]


class CannotCarry(Exception):
    pass


def fetch(download: Download, uri: str, path: Path) -> Any:
    try:
        download(uri, path)
        return json.loads(path.read_text())
    except (OSError, ValueError, SystemExit) as error:
        raise CannotCarry(f"cannot read {uri}: {error}") from error


def carried_entries(verdict: Any, scenario_id: Any) -> list[dict]:
    if not isinstance(verdict, dict):
        raise CannotCarry("the verdict is not a JSON object")
    if (
        verdict.get("mode") != "execute"
        or verdict.get("decision") != "patch_plan"
        or verdict.get("needs_reseed") is not False
    ):
        return []
    if verdict.get("scenario_id") != scenario_id:
        raise CannotCarry("the verdict and the result name different scenarios")
    entries = verdict.get("carried_passes") or []
    return [entry for entry in entries if isinstance(entry, dict)]


def updated_message(message: Any, numbers: list[int]) -> str:
    """Execute's message plus one update naming every carried row, within the limit."""
    label = "check" if len(numbers) == 1 else "checks"
    suffix = f"; update: {label} {', '.join(str(n) for n in numbers)} passed"
    base = " ".join(str(message or "").split())
    room = MESSAGE_LIMIT - len(suffix)
    if len(base) > room:
        base = base[: room - 1].rstrip() + "…" if room > 1 else ""
    text = base + suffix if base else suffix.removeprefix("; ")
    if len(text) > MESSAGE_LIMIT:
        text = text[: MESSAGE_LIMIT - 1].rstrip() + "…"
    return text


def merge(result: dict, carried: list[dict]) -> tuple[dict, list[str]]:
    """Return the merged result and the `expected_result` of each row it turned `pass`."""
    steps = result.get("steps")
    if result.get("status") not in CARRY_FROM or not isinstance(steps, list):
        return result, []
    texts = [
        row.get("expected_result") if isinstance(row, dict) else None for row in steps
    ]
    rows = [dict(row) if isinstance(row, dict) else row for row in steps]
    applied: list[str] = []
    numbers: list[int] = []
    for entry in carried:
        text, frame, evidence = (
            entry.get("expected_result"),
            entry.get("frame_uri"),
            entry.get("evidence"),
        )
        if not (
            isinstance(text, str)
            and texts.count(text) == 1
            and isinstance(frame, str)
            and frame.endswith(FRAME_SUFFIX)
            and isinstance(evidence, str)
            and FRAME_TIMESTAMP.search(evidence)
        ):
            continue
        index = texts.index(text)
        row = rows[index]
        if row.get("verdict") != "inconclusive":
            continue
        rerun = str(row.get("evidence") or "").strip()
        row.update(
            verdict="pass",
            evidence=f"{evidence} The rerun left it inconclusive: {rerun}".strip(),
            artifacts=[frame],
            source="critique",
        )
        applied.append(text)
        numbers.append(index + 1)
    if not applied:
        return result, []
    status = check_report.derived_status(rows)
    merged = {**result, "steps": rows, "status": status, "blocked_by": None}
    merged["reason"] = check_report.STATUS_REASONS.get(status)
    merged["message"] = (
        updated_message(result.get("message"), sorted(numbers))
        if status != "passed"
        else None
    )
    return merged, applied


def carry(
    verdict_uri: str,
    result_uri: str,
    work_dir: Path,
    download: Download,
    upload: Upload,
) -> dict:
    if not result_uri.endswith("/result.json"):
        raise CannotCarry(f"{result_uri} is not an Execute result.json")
    prefix = result_uri.rsplit("/", 1)[0]
    result = fetch(download, result_uri, work_dir / "result.json")
    if not isinstance(result, dict):
        raise CannotCarry("the rerun's result is not a JSON object")
    verdict = fetch(download, verdict_uri, work_dir / "verdict.json")
    carried = carried_entries(verdict, result.get("scenario_id"))
    unchanged = {"changed": False, "carried": []}
    if carried and result.get("status") in CARRY_FROM:
        resolved_uri = result.get("resolved_uri")
        resolved = fetch(download, str(resolved_uri), work_dir / "resolved.json")
        if (
            not isinstance(resolved, dict)
            or resolved.get("critique_verdict_uri") != verdict_uri
        ):
            raise CannotCarry("the rerun was not driven by this verdict")
    merged, applied = merge(result, carried)
    if applied:
        original = work_dir / EXECUTE_COPY
        original.write_text(json.dumps(result, indent=2))
        upload(prefix, EXECUTE_COPY, original)
        out = work_dir / "merged_result.json"
        out.write_text(json.dumps(merged, indent=2))
        upload(prefix, "result.json", out)
        unchanged = {"changed": True, "carried": applied}
    return {
        **unchanged,
        "result_uri": result_uri,
        **{
            field: merged.get(field)
            for field in ("status", "reason", "blocked_by", "message")
        },
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--verdict-uri", required=True)
    parser.add_argument("--result-uri", required=True)
    parser.add_argument("--work-dir")
    args = parser.parse_args(argv)
    with tempfile.TemporaryDirectory() as scratch:
        work_dir = Path(args.work_dir or scratch)
        work_dir.mkdir(parents=True, exist_ok=True)
        try:
            out = carry(
                args.verdict_uri,
                args.result_uri,
                work_dir,
                lambda uri, path: handoff.download(uri, str(path), None),
                lambda prefix, path, local: handoff.upload(prefix, path, str(local)),
            )
        except (CannotCarry, SystemExit) as error:
            print(json.dumps({"changed": False, "error": str(error)}, indent=2))
            return 1
    print(json.dumps(out, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
