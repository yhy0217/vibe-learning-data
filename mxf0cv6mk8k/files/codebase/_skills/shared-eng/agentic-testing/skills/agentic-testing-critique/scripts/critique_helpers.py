#!/usr/bin/env python3
"""Deterministic helpers for the agentic-testing Critique stage. Standard library only.

Usage:
  critique_helpers.py validate <critique.json> [--scenario <plan scenario.json>] \
      [--original-result <result.json>]

An execute critique always needs --original-result.

`validate` checks a critique/*.json file against the contract in
agentic-testing/skills/agentic-testing-critique/SKILL.md and prints the problems; it exits 1
when there are any.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any, Mapping, Sequence

sys.path.insert(0, str(Path(__file__).resolve().parents[3] / "scripts"))
import check_report  # noqa: E402

SCHEMA_VERSION = 2
SHA_PATTERN = re.compile(r"[0-9a-f]{40}")
BACKEND_CITE = re.compile(r"Faire/backend@([0-9a-f]+)")
MODE_DECISIONS = {
    "plan": ("accept", "patch_plan"),
    "seed": ("accept", "reseed", "patch_plan"),
    "execute": ("accept", "relabel", "patch_plan", "reseed"),
}
CATEGORIES = (
    "valid_outcome",
    "test_plan_mistake",
    "execution_mistake",
    "transient_seed_error",
    "seed_mismatch",
    "timing_or_capture",
    "unclear_cause",
    "invalid_check",
    "genuine_block",
    "defect",
)
SEVERITY = (
    "defect",
    "genuine_block",
    "unclear_cause",
    "seed_mismatch",
    "transient_seed_error",
    "execution_mistake",
    "test_plan_mistake",
    "invalid_check",
    "timing_or_capture",
    "valid_outcome",
)
CHECK_ACTIONS = ("keep", "patch", "reseed", "drop", "relabel")
CATEGORY_ACTION = {
    "defect": "keep",
    "execution_mistake": "patch",
    "unclear_cause": "relabel",
}
NO_CHECK_CATEGORIES = ("valid_outcome", "genuine_block")
CAUSE_RELABEL_CATEGORIES = ("unclear_cause", "test_plan_mistake", "seed_mismatch")
RELABEL_STATUSES = ("failed", "inconclusive", "blocked")
BLOCKED_CHECK_VERDICTS = ("blocked", "inconclusive")
SEEDED_FIELDS = (("data", []), ("setting_overrides", {}))
FRAME_SUFFIX = ".frame.png"
FRAME_TIMESTAMP = re.compile(r"\bt=\d+(\.\d+)?s\b")
CRITIQUE_SOURCE = "critique"
UNPATHED_FIELDS = ("steps",)
SKILLS_DIR = Path(__file__).resolve().parents[2]
NOTE_SKILLS = {
    "plan": ("agentic-testing-test-case-generator",),
    "seed": ("agentic-testing-seed",),
    "execute": (
        "agentic-testing-execute-web",
        "agentic-testing-execute-mobile",
        "agentic-testing-test-case-generator",
    ),
}


def _text(value: Any) -> bool:
    return isinstance(value, str) and bool(value.strip())


def expected_results(scenario: Mapping[str, Any]) -> list[Any]:
    """The `expected_result` of each step, None for a step that has none."""
    steps = scenario.get("steps")
    return [
        step.get("expected_result") if isinstance(step, Mapping) else None
        for step in (steps if isinstance(steps, list) else [])
    ]


def cites_a_video_frame(check: Mapping[str, Any]) -> bool:
    artifacts = check.get("artifacts")
    evidence = check.get("evidence")
    return (
        isinstance(artifacts, list)
        and any(isinstance(a, str) and a.endswith(FRAME_SUFFIX) for a in artifacts)
        and isinstance(evidence, str)
        and bool(FRAME_TIMESTAMP.search(evidence))
    )


def frame_problems(result: Mapping[str, Any], original: Any) -> list[str]:
    """A `steps` row may become `pass` only from `inconclusive`, citing a cut video frame."""
    if not isinstance(original, Mapping):
        return ["--original-result must be the Execute result object"]
    before = original.get("steps")
    after = result.get("steps")
    if not isinstance(before, list) or not isinstance(after, list):
        return []
    if len(before) != len(after):
        return ["revised_result.steps must keep one row per original steps row"]
    found: list[str] = []
    for index, (old, new) in enumerate(zip(before, after)):
        if not (isinstance(old, Mapping) and isinstance(new, Mapping)):
            continue
        if new.get("verdict") == "fail" and old.get("verdict") != "fail":
            artifacts = new.get("artifacts")
            evidence = new.get("evidence")
            if (
                isinstance(artifacts, list)
                and any(
                    isinstance(a, str) and a.endswith(FRAME_SUFFIX) for a in artifacts
                )
            ) or (isinstance(evidence, str) and FRAME_TIMESTAMP.search(evidence)):
                found.append(
                    f"revised_result.steps[{index}] may not become fail from a "
                    f"cut video frame"
                )
            continue
        if new.get("verdict") != "pass" or old.get("verdict") == "pass":
            continue
        if old.get("verdict") != "inconclusive":
            found.append(
                f"revised_result.steps[{index}] may become pass only from inconclusive"
            )
        elif not cites_a_video_frame(new):
            found.append(
                f"revised_result.steps[{index}] becomes pass without a cited "
                f"{FRAME_SUFFIX} artifact and a t=<seconds>s timestamp in evidence"
            )
        elif new.get("source") != CRITIQUE_SOURCE:
            found.append(
                f"revised_result.steps[{index}] becomes pass from a frame without "
                f"source {CRITIQUE_SOURCE}"
            )
    return found


def scenario_verdict(entries: Sequence[Mapping[str, Any]]) -> tuple[str, str | None]:
    """The decision and category a scenario's `check_verdicts` give.

    Any `patch`, `drop`, or `reseed` makes one rerun that carries them all; else any
    `relabel` is applied; else the result is accepted. The category is the entry
    category that comes first in SEVERITY, or None with no entries.
    """
    actions = {entry.get("action") for entry in entries}
    if actions & {"patch", "drop"}:
        decision = "patch_plan"
    elif "reseed" in actions:
        decision = "reseed"
    elif "relabel" in actions:
        decision = "relabel"
    else:
        decision = "accept"
    categories = [entry.get("category") for entry in entries]
    return decision, min(categories, key=SEVERITY.index) if categories else None


def check_verdict_problems(
    doc: Mapping[str, Any],
    scenario: Mapping[str, Any] | None,
    original: Any,
) -> list[str]:
    """Check an execute critique's per-check verdicts and what they derive."""
    entries = doc.get("check_verdicts")
    if not isinstance(entries, list):
        return ["check_verdicts must be a list in execute mode"]
    found: list[str] = []
    by_id: dict[int, Mapping[str, Any]] = {}
    for index, entry in enumerate(entries):
        where = f"check_verdicts[{index}]"
        if not isinstance(entry, Mapping):
            found.append(f"{where} must be an object")
            continue
        check_id = entry.get("check_id")
        if not isinstance(check_id, int) or isinstance(check_id, bool) or check_id < 1:
            found.append(f"{where}.check_id must be an integer >= 1")
        elif check_id in by_id:
            found.append(f"{where}.check_id {check_id} is listed twice")
        else:
            by_id[check_id] = entry
        category, action = entry.get("category"), entry.get("action")
        if category not in CATEGORIES:
            found.append(f"{where}.category must be one of {CATEGORIES}")
        if action not in CHECK_ACTIONS:
            found.append(f"{where}.action must be one of {CHECK_ACTIONS}")
        elif category in CATEGORIES and CATEGORY_ACTION.get(category, action) != action:
            found.append(
                f"{where}: category {category} needs action {CATEGORY_ACTION[category]}"
            )
        if not _text(entry.get("rationale")):
            found.append(f"{where}.rationale must be non-empty")
    if found:
        return found
    decision, category = scenario_verdict(entries)
    if doc.get("decision") != decision:
        found.append(f"decision must be {decision} for these check_verdicts")
    if category is None and doc.get("category") not in NO_CHECK_CATEGORIES:
        found.append(
            f"with no check_verdicts the category must be one of {NO_CHECK_CATEGORIES}"
        )
    elif category is not None and doc.get("category") != category:
        found.append(f"category must be {category}, the most severe in check_verdicts")
    before = original.get("steps") if isinstance(original, Mapping) else None
    if isinstance(before, list):
        for number, old in enumerate(before, 1):
            verdict = old.get("verdict") if isinstance(old, Mapping) else None
            entry = by_id.get(number)
            if entry is None and verdict in ("fail", "inconclusive"):
                found.append(
                    f"check_verdicts needs an entry for check_id {number}, a {verdict} check"
                )
            elif (
                entry
                and verdict == "fail"
                and entry["action"] == "keep"
                and entry["category"] != "defect"
            ):
                found.append(
                    f"check_id {number} keeps a fail, which only category defect may do"
                )
            elif (
                entry
                and verdict != "fail"
                and entry["action"] == "relabel"
                and entry["category"] in CAUSE_RELABEL_CATEGORIES
            ):
                found.append(
                    f"check_id {number}: category {entry['category']} turns a fail "
                    f"check inconclusive"
                )
        found += [
            f"check_verdicts check_id {number} is not a steps row in the result"
            for number in sorted(by_id)
            if number > len(before)
        ]
        revised = doc.get("revised_result")
        after = revised.get("steps") if isinstance(revised, Mapping) else None
        if (
            decision == "relabel"
            and isinstance(after, list)
            and len(after) == len(before)
        ):
            for number, (old, new) in enumerate(zip(before, after), 1):
                if not (isinstance(old, Mapping) and isinstance(new, Mapping)):
                    continue
                entry = by_id.get(number)
                if old.get("verdict") != new.get("verdict") and (
                    entry is None or entry["action"] != "relabel"
                ):
                    found.append(
                        f"check_id {number} changes its verdict without a relabel entry"
                    )
                if (
                    entry
                    and entry["action"] == "relabel"
                    and entry["category"] in CAUSE_RELABEL_CATEGORIES
                    and old.get("verdict") == "fail"
                    and new.get("verdict") != "inconclusive"
                ):
                    found.append(
                        f"check_id {number}: category {entry['category']} turns a fail "
                        f"check inconclusive"
                    )
    patched = doc.get("revised_scenario")
    if (
        decision == "patch_plan"
        and isinstance(patched, Mapping)
        and isinstance(before, list)
    ):
        kept = expected_results(patched)
        for number, entry in sorted(by_id.items()):
            row = before[number - 1] if number <= len(before) else None
            if (
                entry["category"] == "defect"
                and isinstance(row, Mapping)
                and row.get("expected_result") not in kept
            ):
                found.append(
                    f"check_id {number} is a defect check; the patch must keep its "
                    "expected_result word for word"
                )
    return found


def changed_path(
    scenario: Mapping[str, Any], patched: Mapping[str, Any], step: Any
) -> list[str]:
    """What a patch changes besides the steps after `step`, a row's `step_number`.

    Steps 1 to `step` stay whole, every key. A row without a valid `step_number`
    rests on every step. `resolved.json`'s scenario
    may leave `app` out when it is the plan's; it then counts as the patch's `app`,
    which the patch copies from `resolved.json`.
    """
    steps = scenario.get("steps") or []
    revised = patched.get("steps") or []
    if isinstance(step, int) and not isinstance(step, bool) and 1 <= step <= len(steps):
        changed = [] if steps[:step] == revised[:step] else [f"steps 1 to {step}"]
    else:
        changed = [] if steps == revised else ["steps"]
    empty = dict(SEEDED_FIELDS)
    before = {"app": patched.get("app"), **scenario}
    for field in sorted((set(before) | set(patched)) - set(UNPATHED_FIELDS)):
        if (before.get(field) or empty.get(field)) != (
            patched.get(field) or empty.get(field)
        ):
            changed.append(field)
    return changed


def carried_pass_problems(
    doc: Mapping[str, Any],
    scenario: Mapping[str, Any] | None,
    original: Any,
) -> list[str]:
    """Check `carried_passes`, the frame-proven passes a rerun keeps.

    The field is optional; a missing one means `[]`. Only an execute `patch_plan` with
    `needs_reseed: false` may list entries, since new data may not match the same
    check. Each entry must be an `inconclusive` `steps` row of the original result
    that a cut video frame proved, with a `relabel` `timing_or_capture` entry.
    `revised_scenario` keeps its `expected_result` word for word, once, and the
    patch changes nothing but the steps after the row's `step_number`.
    """
    entries = doc.get("carried_passes", [])
    if not isinstance(entries, list):
        return ["carried_passes must be a list"]
    if not entries:
        return []
    if (
        doc.get("mode") != "execute"
        or doc.get("decision") != "patch_plan"
        or doc.get("needs_reseed") is not False
    ):
        return [
            "carried_passes must be [] unless an execute patch_plan has "
            "needs_reseed false"
        ]
    before = original.get("steps") if isinstance(original, Mapping) else None
    if not isinstance(before, list):
        return ["carried_passes needs --original-result"]
    if scenario is None:
        return ["carried_passes needs --scenario"]
    rerun = doc.get("revised_scenario")
    if not isinstance(rerun, Mapping):
        return []
    texts = [
        old.get("expected_result") if isinstance(old, Mapping) else None
        for old in before
    ]
    kept = expected_results(rerun)
    verdicts = {
        e.get("check_id"): e
        for e in doc.get("check_verdicts") or []
        if isinstance(e, Mapping)
    }
    frame_dir = f"/critique/{doc.get('scenario_id')}/"
    found: list[str] = []
    seen: set[str] = set()
    for index, entry in enumerate(entries):
        where = f"carried_passes[{index}]"
        if not isinstance(entry, Mapping) or not _text(entry.get("expected_result")):
            found.append(f"{where} must be an object with the row's expected_result")
            continue
        text = entry["expected_result"]
        if text in seen:
            found.append(f"{where}: this expected_result is listed twice")
            continue
        seen.add(text)
        frame = entry.get("frame_uri")
        if not (
            isinstance(frame, str)
            and frame.endswith(FRAME_SUFFIX)
            and frame_dir in frame
        ):
            found.append(
                f"{where}.frame_uri must be a {FRAME_SUFFIX} under critique/<scenario_id>/"
            )
        evidence = entry.get("evidence")
        if not (isinstance(evidence, str) and FRAME_TIMESTAMP.search(evidence)):
            found.append(
                f"{where}.evidence must give the frame's t=<seconds>s timestamp"
            )
        if texts.count(text) != 1:
            found.append(
                f"{where}: the result must have exactly one steps row with this expected_result"
            )
            continue
        number = texts.index(text) + 1
        if before[number - 1].get("verdict") != "inconclusive":
            found.append(f"{where}: only an inconclusive row may carry a pass")
        verdict = verdicts.get(number)
        if not verdict or (verdict.get("action"), verdict.get("category")) != (
            "relabel",
            "timing_or_capture",
        ):
            found.append(
                f"{where}: check_id {number} needs a relabel entry with category "
                "timing_or_capture"
            )
        if kept.count(text) != 1:
            found.append(
                f"{where}: revised_scenario must keep this expected_result word for word, once"
            )
        changed = changed_path(scenario, rerun, before[number - 1].get("step_number"))
        if changed:
            found.append(
                f"{where}: the patch changes {', '.join(changed)}; only steps after "
                "the row's step_number may change"
            )
    return found


def revised_result_problems(result: Any, original: Any = None) -> list[str]:
    if not isinstance(result, Mapping):
        return ["revised_result must be an object"]
    found = [] if original is not None else ["a relabel needs --original-result"]
    status = result.get("status")
    if status == "passed":
        if original is not None and (
            not isinstance(original, Mapping)
            or original.get("status") != "inconclusive"
        ):
            return ["relabel to passed is allowed only from an inconclusive result"]
    elif status not in RELABEL_STATUSES:
        return found + [f"revised_result.status must be one of {RELABEL_STATUSES}"]
    if original is not None:
        found += frame_problems(result, original)
    blocked_by, reason = check_report.scenario_tags(result)
    if status == "blocked":
        if reason is None:
            found.append(
                "revised_result blocked_by and reason are not a valid pair in "
                "check_report.BLOCKED_REASONS"
            )
    else:
        if result.get("reason") != reason:
            found.append(f"revised_result.reason for {status} must be {reason}")
        if result.get("blocked_by") is not None:
            found.append(f"revised_result.blocked_by for {status} must be null")
    message = result.get("message")
    if not _text(message):
        found.append("revised_result.message must be a non-empty sentence")
    elif status == "inconclusive" and (
        "\n" in message or "\r" in message or len(message.strip()) > 120
    ):
        found.append(
            "revised_result.message for inconclusive must be one line of 120 characters or fewer"
        )
    rows = result.get("steps")
    if not isinstance(rows, list) or not all(isinstance(c, Mapping) for c in rows):
        found.append("revised_result.steps must be a list of row objects")
    elif status == "blocked":
        if any(c.get("verdict") not in BLOCKED_CHECK_VERDICTS for c in rows):
            found.append(
                "a blocked revised_result may carry only blocked or inconclusive rows"
            )
    elif not rows or check_report.derived_status(rows) != status:
        found.append("revised_result.status does not match its steps rows")
    return found


def changes_seeded_data(
    scenario: Mapping[str, Any] | None, patched: Mapping[str, Any] | None
) -> bool:
    """Whether the patch changes `data` or `setting_overrides`; a missing field is empty."""
    if scenario is None or patched is None:
        return False
    return any(
        (scenario.get(field) or empty) != (patched.get(field) or empty)
        for field, empty in SEEDED_FIELDS
    )


def expected_needs_reseed(
    mode: str,
    decision: Any,
    category: Any,
    scenario: Mapping[str, Any] | None,
    patched: Mapping[str, Any] | None = None,
    reseeds: bool = False,
) -> bool | None:
    """The `needs_reseed` value the references require, or None when it is free.

    A patch that changes `data` or `setting_overrides` needs a reseed, and one that
    changes neither does not. In execute mode a patch of a mutating scenario, a patch
    that flips `mutates` to true, a `seed_mismatch` patch, and a patch whose
    `check_verdicts` reseed a check also need one.
    """
    if mode == "plan":
        return False
    if decision == "reseed" or (
        mode == "execute" and decision == "patch_plan" and reseeds
    ):
        return True
    if decision in ("accept", "relabel"):
        return False
    if decision == "patch_plan" and scenario is not None:
        if changes_seeded_data(scenario, patched):
            return True
        return mode == "execute" and (
            category == "seed_mismatch"
            or any(
                item is not None and item.get("mutates") is True
                for item in (scenario, patched)
            )
        )
    return None


def needs_reseed_problem(
    mode: str, decision: Any, expected: bool, changed: bool
) -> str:
    message = f"needs_reseed must be {str(expected).lower()} for {mode} {decision}"
    if mode == "plan" or decision != "patch_plan":
        return message
    if changed:
        return f"{message}: revised_scenario changes data or setting_overrides"
    if not expected:
        return f"{message}: revised_scenario changes neither data nor setting_overrides"
    return message


def backend_problems(doc: Mapping[str, Any]) -> list[str]:
    """Check `backend_sha` and every `Faire/backend@<sha>` citation in the rationale."""
    backend_sha = doc.get("backend_sha")
    if backend_sha is not None and not (
        isinstance(backend_sha, str) and SHA_PATTERN.fullmatch(backend_sha)
    ):
        return ["backend_sha must be null or 40 lowercase hex characters"]
    rationale = doc.get("rationale")
    cites = BACKEND_CITE.findall(rationale) if isinstance(rationale, str) else []
    if cites and backend_sha is None:
        return ["a Faire/backend@ citation needs backend_sha"]
    wrong = sorted(
        {cite for cite in cites if len(cite) < 7 or not backend_sha.startswith(cite)}
    )
    if wrong:
        return [f"Faire/backend@ citations {wrong} do not match backend_sha"]
    return []


def revision_problems(doc: Mapping[str, Any]) -> list[str]:
    """Check the embedded `revised_plan` / `revised_scenario` against the decision."""
    mode = doc.get("mode")
    patch = doc.get("decision") == "patch_plan"
    field = "revised_plan" if mode == "plan" else "revised_scenario"
    other = "revised_scenario" if mode == "plan" else "revised_plan"
    found: list[str] = []
    if doc.get(other) is not None:
        found.append(f"{other} must be null in {mode} mode")
    revision = doc.get(field)
    if not patch:
        if revision is not None:
            found.append(f"{field} must be null unless decision is patch_plan")
        return found
    if mode == "plan":
        if not (
            isinstance(revision, Mapping)
            and isinstance(revision.get("scenarios"), list)
        ):
            found.append("a plan patch_plan needs revised_plan, the whole revised plan")
    elif not isinstance(revision, Mapping):
        found.append(f"a {mode} patch_plan needs revised_scenario, one scenario")
    else:
        if revision.get("id") != doc.get("scenario_id"):
            found.append(
                "revised_scenario id does not match the critique's scenario_id"
            )
        if not isinstance(revision.get("mutates"), bool):
            found.append("revised_scenario needs a boolean mutates")
    return found


def validate_critique(
    doc: Any,
    scenario: Mapping[str, Any] | None = None,
    original: Mapping[str, Any] | None = None,
) -> list[str]:
    """Return the problems with a critique document; empty means valid.

    `original` is Execute's `result.json`; a relabel to `passed` needs it, and with
    it every `steps` row that becomes `pass` must have been `inconclusive` and cite
    a video frame the Critique cut.

    `scenario` is the plan scenario under review; a seed or execute `patch_plan`
    needs it, because `needs_reseed` must be true exactly when `revised_scenario`
    changes its `data` or `setting_overrides`, or, in execute mode, when either is
    `mutates: true` or the category is `seed_mismatch`. `carried_passes` entries
    are checked against `original` and `revised_scenario`.
    """
    if not isinstance(doc, Mapping):
        return ["critique must be a JSON object"]
    found: list[str] = []
    if doc.get("schema_version") != SCHEMA_VERSION:
        found.append(f"schema_version must be {SCHEMA_VERSION}")
    mode = doc.get("mode")
    decision = doc.get("decision")
    if mode not in MODE_DECISIONS:
        return found + [f"mode must be one of {tuple(MODE_DECISIONS)}"]
    if decision not in MODE_DECISIONS[mode]:
        found.append(f"decision {decision!r} is not allowed in {mode} mode")
    scenario_id = doc.get("scenario_id")
    if mode == "plan":
        if scenario_id is not None:
            found.append("scenario_id must be null in plan mode")
    elif not _text(scenario_id):
        found.append(f"scenario_id is required in {mode} mode")
    if doc.get("category") not in CATEGORIES:
        found.append(f"category must be one of {CATEGORIES}")
    elif mode != "execute" and doc.get("category") == "execution_mistake":
        found.append("category execution_mistake needs an execute patch_plan")
    elif mode != "execute" and doc.get("category") == "unclear_cause":
        found.append(
            "category unclear_cause needs an execute relabel that turns a fail "
            "check inconclusive"
        )
    if not _text(doc.get("rationale")):
        found.append("rationale must be non-empty")
    prior = doc.get("prior_last_attempt")
    if mode == "execute":
        if not isinstance(prior, int) or isinstance(prior, bool) or prior < 1:
            found.append("prior_last_attempt must be an integer >= 1 in execute mode")
    elif prior is not None:
        found.append("prior_last_attempt must be null outside execute mode")
    found += revision_problems(doc)
    found += backend_problems(doc)
    patched = doc.get("revised_scenario")
    if not (isinstance(patched, Mapping) and isinstance(patched.get("mutates"), bool)):
        patched = None
    if scenario is not None:
        if not isinstance(scenario, Mapping) or not isinstance(
            scenario.get("mutates"), bool
        ):
            found.append("--scenario must be one plan scenario with a boolean mutates")
            scenario = None
        elif scenario.get("id") != doc.get("scenario_id"):
            found.append("--scenario id does not match the critique's scenario_id")
            scenario = None
    entries = doc.get("check_verdicts") if mode == "execute" else None
    entries = (
        [e for e in entries if isinstance(e, Mapping)]
        if isinstance(entries, list)
        else []
    )
    if mode == "execute":
        found += check_verdict_problems(doc, scenario, original)
    found += carried_pass_problems(doc, scenario, original)
    if (
        doc.get("category") == "execution_mistake"
        and all(
            e.get("category") == "execution_mistake"
            for e in entries
            if e.get("action") in ("patch", "drop")
        )
        and scenario is not None
        and patched is not None
        and (
            expected_results(scenario) != expected_results(patched)
            or any(
                (scenario.get(field) or empty) != (patched.get(field) or empty)
                for field, empty in SEEDED_FIELDS
            )
        )
    ):
        found.append(
            "an execution_mistake patch rewrites step text only; it keeps every "
            "expected_result, data, and setting_overrides"
        )
    needs_reseed = doc.get("needs_reseed")
    if not isinstance(needs_reseed, bool):
        found.append("needs_reseed must be a boolean")
    else:
        if mode != "plan" and decision == "patch_plan" and scenario is None:
            found.append(f"a {mode} patch_plan needs --scenario to check needs_reseed")
        expected = expected_needs_reseed(
            mode,
            decision,
            doc.get("category"),
            scenario,
            patched,
            any(e.get("action") == "reseed" for e in entries),
        )
        if expected is not None and needs_reseed != expected:
            found.append(
                needs_reseed_problem(
                    mode, decision, expected, changes_seeded_data(scenario, patched)
                )
            )
    revised = doc.get("revised_result")
    if decision == "relabel":
        found += revised_result_problems(revised, original)
    elif revised is not None:
        found.append("revised_result must be null unless decision is relabel")
    found += skill_note_problems(doc.get("suggested_skill_fix"), mode)
    found += discrepancy_problems(mode, decision, doc.get("discrepancies"))
    return found


def skill_note_problems(fix: Any, mode: Any = None) -> list[str]:
    """`suggested_skill_fix` is null, or a list of notes that each name a `rule`.

    Each `target_skill` is a folder under `skills/` that `NOTE_SKILLS` allows in `mode`.
    """
    if fix is None:
        return []
    if not isinstance(fix, list):
        return ["suggested_skill_fix must be null or a list of skill notes"]
    found = [
        f"suggested_skill_fix[{n}] needs non-empty {field}"
        for n, note in enumerate(fix)
        for field in ("target_skill", "rule", "suggestion")
        if not (isinstance(note, Mapping) and _text(note.get(field)))
    ]
    folders = {p.name for p in SKILLS_DIR.iterdir() if (p / "SKILL.md").is_file()}
    allowed = NOTE_SKILLS.get(mode, ())
    for n, note in enumerate(fix):
        skill = note.get("target_skill") if isinstance(note, Mapping) else None
        if not _text(skill):
            continue
        if skill not in folders:
            found.append(
                f"suggested_skill_fix[{n}] target_skill {skill!r} is not a skill"
            )
        elif skill not in allowed:
            found.append(
                f"suggested_skill_fix[{n}] target_skill {skill!r} is not allowed in "
                f"{mode} mode; use one of {', '.join(allowed)}"
            )
    return found


def discrepancy_problems(mode: Any, decision: Any, entries: Any) -> list[str]:
    """Execute verdicts may list PR claims the code contradicts, in the plan's shape."""
    if entries is None or entries == []:
        return []
    if mode != "execute":
        return [
            "discrepancies is execute only; a plan patch writes them in revised_plan"
        ]
    if not isinstance(entries, list):
        return ["discrepancies must be a list"]
    found: list[str] = []
    if decision != "patch_plan":
        found.append(
            "discrepancies need a patch_plan: they explain a patched or dropped check"
        )
    for n, entry in enumerate(entries):
        if not isinstance(entry, Mapping):
            found.append(f"discrepancies[{n}] must be an object")
            continue
        for field in ("claim", "code_does"):
            if not _text(entry.get(field)):
                found.append(f"discrepancies[{n}] needs non-empty {field}")
        consequence = entry.get("consequence")
        if consequence is not None and not _text(consequence):
            found.append(f"discrepancies[{n}] consequence must be text or null")
    return found


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    check = sub.add_parser("validate")
    check.add_argument("critique", type=Path)
    check.add_argument("--scenario", type=Path)
    check.add_argument("--original-result", type=Path)
    args = parser.parse_args(argv)
    scenario = json.loads(args.scenario.read_text()) if args.scenario else None
    original = (
        json.loads(args.original_result.read_text()) if args.original_result else None
    )
    doc = json.loads(args.critique.read_text())
    found = validate_critique(doc, scenario, original)
    if (
        original is None
        and isinstance(doc, Mapping)
        and doc.get("mode") == "execute"
        and doc.get("decision") != "relabel"
    ):
        found.append("an execute critique needs --original-result")
    print(json.dumps({"ok": not found, "problems": found}, indent=2))
    return int(bool(found))


if __name__ == "__main__":
    sys.exit(main())
