#!/usr/bin/env python3
"""Grade a run's ``final-run-outcome.json`` against a known-good baseline.

Reduces a run-outcome record to a canonical *decision* and compares it to the
baseline, ignoring volatile per-run metadata (run id, timestamps, PR/task URLs,
per-entry status, counts). The decision has two signals: ``health``
(``analysis_status``) and ``accuracy`` (action taken plus the set of commits it
would revert and tests it would re-jail). Each flow selects a decision-spec (see
``DECISION_SPECS``). ``action`` is mode-independent at the source (production and
shadow both emit ``revert``), so a baseline captured from a real production run
grades against a shadow eval re-run.

Usage:
  compare_run_outcome.py --candidate <final-run-outcome.json> --baseline <baseline.json> [--flow <name>]

Exit codes: 0 = decision matches; 1 = mismatch; 2 = usage / load error.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any

# --- Decision specs --------------------------------------------------------
# Per flow, which final-run-outcome.json fields form the graded decision:
# - scalars: top-level fields compared for exact equality.
# - sets:    list fields compared as an unordered set of entries, each reduced to
#            an identity by dropping the listed volatile sub-fields.

_CULPRIT_FINDER_SPEC: dict[str, Any] = {
    "health": {"scalars": ["analysis_status"]},
    "accuracy": {
        "scalars": ["action", "no_action_reason"],
        "sets": {
            # reverts[] identity is the culprit SHA; drop per-run fields.
            "reverts": {"drop": ["revert_pr_url", "samurai_task_url", "status"]},
            # re_jails[] identity is the tests set; drop reason (free text) too.
            "re_jails": {"drop": ["reJailPr", "samurai_task_url", "status", "reason"]},
        },
    },
}

# Flow name -> decision-spec; flows with the same decision shape share one.
DECISION_SPECS: dict[str, dict[str, Any]] = {
    "e2e_failure_culprit_finder_v2": _CULPRIT_FINDER_SPEC,
    "e2e_smoke_test_culprit_finder": _CULPRIT_FINDER_SPEC,
}
DEFAULT_SPEC = _CULPRIT_FINDER_SPEC


def spec_for_flow(flow: str | None) -> dict[str, Any]:
    """Decision-spec for a flow name, falling back to the default spec."""
    return DECISION_SPECS.get(flow or "", DEFAULT_SPEC)


# --- Canonicalization ------------------------------------------------------


def _canonical(value: Any) -> str:
    """Stable JSON string for set membership and equality."""
    return json.dumps(value, sort_keys=True, separators=(",", ":"), default=str)


def _canonical_set(entries: Any, drop: list[str]) -> list[str]:
    """Reduce a list of entries to a sorted list of identity keys.

    Each dict entry is stripped of its volatile sub-fields, then serialized;
    non-dict entries are kept as-is. The result is sorted so it is
    order-independent and deterministic.
    """
    if not isinstance(entries, list):
        return []
    drop_set = set(drop)
    identities: list[str] = []
    for entry in entries:
        if isinstance(entry, dict):
            identity: Any = {k: v for k, v in entry.items() if k not in drop_set}
        else:
            identity = entry
        identities.append(_canonical(identity))
    return sorted(identities)


def extract_decision(outcome: dict, spec: dict[str, Any]) -> dict[str, Any]:
    """Reduce a full ``final-run-outcome.json`` to its graded decision."""
    decision: dict[str, Any] = {}
    for group, group_spec in spec.items():
        block: dict[str, Any] = {}
        for field in group_spec.get("scalars", []):
            block[field] = outcome.get(field)
        for field, field_spec in group_spec.get("sets", {}).items():
            block[field] = _canonical_set(
                outcome.get(field), field_spec.get("drop", [])
            )
        decision[group] = block
    return decision


# --- Comparison ------------------------------------------------------------


def _diff_block(baseline: dict, candidate: dict) -> list[dict]:
    """Field-level diffs between two extracted decision blocks."""
    diffs: list[dict] = []
    for field in sorted(set(baseline) | set(candidate)):
        want = baseline.get(field)
        got = candidate.get(field)
        if want == got:
            continue
        if isinstance(want, list) or isinstance(got, list):
            want_set, got_set = set(want or []), set(got or [])
            diffs.append(
                {
                    "field": field,
                    "missing": sorted(want_set - got_set),  # expected, not in run
                    "unexpected": sorted(got_set - want_set),  # in run, not expected
                }
            )
        else:
            diffs.append({"field": field, "expected": want, "actual": got})
    return diffs


def compare(baseline: dict, candidate: dict, spec: dict[str, Any]) -> dict[str, Any]:
    """Compare two run-outcome records; return a structured, per-signal verdict."""
    want = extract_decision(baseline, spec)
    got = extract_decision(candidate, spec)
    groups: dict[str, Any] = {}
    passed = True
    for group in spec:
        diffs = _diff_block(want.get(group, {}), got.get(group, {}))
        groups[group] = {"passed": not diffs, "diffs": diffs}
        passed = passed and not diffs
    return {"passed": passed, "groups": groups, "expected": want, "actual": got}


# --- CLI -------------------------------------------------------------------


def _load(path: str) -> dict:
    data = json.loads(Path(path).read_text())
    if not isinstance(data, dict):
        raise ValueError(f"{path} must contain a JSON object")
    return data


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Grade a run-outcome record against a baseline."
    )
    parser.add_argument(
        "--candidate", required=True, help="Path to the run's final-run-outcome.json"
    )
    parser.add_argument(
        "--baseline", required=True, help="Path to the known-good baseline"
    )
    parser.add_argument(
        "--flow",
        default=None,
        help="Flow name selecting the decision-spec; "
        "defaults to the candidate's workflow_name.",
    )
    return parser.parse_args(argv)


def grade(baseline: dict, candidate: dict, flow: str | None = None) -> dict:
    """Compare a candidate against a baseline, defaulting the flow from either."""
    flow = flow or candidate.get("workflow_name") or baseline.get("workflow_name")
    result = compare(baseline, candidate, spec_for_flow(flow))
    result["flow"] = flow
    return result


def main(argv: list[str] | None = None) -> int:
    args = _parse_args(argv)
    try:
        candidate = _load(args.candidate)
        baseline = _load(args.baseline)
    except (OSError, ValueError) as exc:
        print(json.dumps({"passed": False, "error": str(exc)}, indent=2))
        return 2
    result = grade(baseline, candidate, args.flow)
    print(json.dumps(result, indent=2))
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
