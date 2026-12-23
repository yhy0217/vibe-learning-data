#!/usr/bin/env python3
"""Write a test_plan object (read from stdin as JSON) to the given path, stamping
generated_at and, when the sibling pr_context.json has a timestamp, generation_duration_seconds.

Refuses a plan whose steps or optional scenario fields break the plan shape in
agentic-testing/references/handoff.md, or whose `coverage` does not account for the
analysis: when the sibling pr_context.json lists `pr_analysis.test_worthy_changes`,
every change needs one `coverage` entry that names the scenarios covering it, no entry
may name a change the analysis did not record, and every scenario must cover at least
one change. A scenario the run cannot reach carries `blocked_reason` and stays in
`coverage`; no other list holds blocked work.

A change leaves `coverage` in only two cases, listed in the top-level
`untested_changes: [{"change": "<verbatim description>", "kind": "<kind>", "reason": "<why>"}]`:
`kind` is `not_in_diff` when the PR diff does not change it (an indirect change or a
deletion counts as changed), or `not_observable` when the diff changes it but no saved
evidence (a screenshot, the element tree, a value Execute reads, or a timestamped
frame the Critique cuts from the run video) can show it. A change with
any testable part stays in `coverage`. Each listed change counts as accounted for and
must not also appear in `coverage`. `scenarios` may be empty only when every analysed
change is listed there; the script then prints `PLAN_SKIPPED no testable changes`.

Usage: write_test_plan.py <path-to-test_plan.json>
       write_test_plan.py --scenario-patch <dir>/revised_scenario.json [--seeded-steps]

Patch mode reads one scenario object (or `{"scenario": {...}}`) from stdin, applies the
scenario-level checks only (no coverage), and writes the bare scenario object. The
Critique writes it in a local directory whose `test_plan.json` is the run's plan, and
embeds the result as `revised_scenario` in its
`critique/<id>_<mode>_critique_verdict.json`; nothing else is uploaded.
`--seeded-steps`, which only an execute Critique passes, takes each step in Seed's
shape, `{step}` or `{step, expected_result}` with no evidence keys, because an
execute patch starts from Seed's rewritten scenario.
"""
import datetime
import json
import os
import re
import sys
import tempfile
from pathlib import Path

SCENARIO_FIELDS = {
    "app": re.compile(r"[a-z][a-z0-9-]*"),
    "viewport": re.compile(r"desktop|mobile|tablet"),
    "viewport_dimensions": re.compile(r"[1-9][0-9]{1,4}x[1-9][0-9]{1,4}"),
    "locale": re.compile(r"[a-z]{2}(?:_[A-Z]{2})?"),
    "country": re.compile(r"[A-Z]{3}"),
    "priority": re.compile(r"P[0-3]"),
    # Execute pastes it into a shell command and a sign-in URL: plain path characters
    # only, every segment non-empty and neither `.` nor `..`, so no `//host` either.
    # No `%`: a route holds no parameter or token, so it never needs percent-encoding,
    # and `%2e%2e` would decode to `..`.
    "entry_route": re.compile(r"/|(?:/(?!\.{1,2}(?:/|$))[A-Za-z0-9._~-]+)+/?"),
}


def required_apps_problems(name: str, scenario: dict, plan_app) -> list[str]:
    """`required_apps` goes into Execute's shell command, so each name is a plain app name."""
    apps = scenario["required_apps"]
    pattern = SCENARIO_FIELDS["app"]
    if not (
        isinstance(apps, list)
        and apps
        and all(isinstance(app, str) and pattern.fullmatch(app) for app in apps)
        and len(set(apps)) == len(apps)
    ):
        return [
            f"{name}: required_apps is {apps!r}; list each app's name once, "
            "or leave it out"
        ]
    own = scenario.get("app", plan_app)
    if isinstance(own, str) and own not in apps:
        return [f"{name}: required_apps must include the scenario's own app {own!r}"]
    return []


STEP_KEYS = {"step", "expected_result", "step_evidence", "expected_result_evidence"}
SEEDED_STEP_KEYS = ({"step"}, {"step", "expected_result"})


def step_problems(name: str, scenario: dict, seeded: bool = False) -> list[str]:
    """Each step is an object with its `step`, its `expected_result`, and the evidence behind each.

    `seeded` steps are Seed's shape instead: `{step}` or `{step, expected_result}`.
    """
    found = [
        f"{name}: {key} is not a plan field; put each expected result and its evidence in its step"
        for key in ("checks", "step_results", "check_evidence")
        if key in scenario
    ]
    blocked = "blocked_reason" in scenario
    steps = scenario.get("steps", [] if blocked else None)
    if not (isinstance(steps, list) and (steps or blocked)) or not all(
        isinstance(item, dict)
        and (set(item) in SEEDED_STEP_KEYS if seeded else set(item) == STEP_KEYS)
        and all(isinstance(item[key], str) and item[key].strip() for key in item)
        for item in steps
    ):
        if seeded:
            found.append(
                f"{name}: give every seeded step as {{step}} or {{step, expected_result}}, "
                "non-empty strings, with no evidence keys"
            )
            return found
        found.append(
            f"{name}: give every step as {{step, expected_result, step_evidence, "
            "expected_result_evidence}, all non-empty strings; each evidence cites "
            "the file and line or symbol, or the spec source, behind its field"
        )
    return found


def squashed(text) -> str:
    return " ".join(str(text).split())


def analysed_changes(pr_context: dict | None) -> list[str]:
    analysis = (pr_context or {}).get("pr_analysis") or {}
    return [
        squashed(change.get("description"))
        for change in analysis.get("test_worthy_changes") or []
        if isinstance(change, dict) and str(change.get("description") or "").strip()
    ]


UNTESTED_KINDS = ("not_in_diff", "not_observable")


def untested_problems(plan: dict, changes: list[str]) -> tuple[list[str], list[str]]:
    """Return (problems, squashed changes) for the plan's `untested_changes`."""
    entries = plan.get("untested_changes")
    if entries is None:
        return [], []
    if not isinstance(entries, list):
        return ["untested_changes must be a list of {change, kind, reason} objects"], []
    found, removed = [], []
    for index, entry in enumerate(entries):
        name = f"untested_changes[{index}]"
        if not isinstance(entry, dict) or not str(entry.get("change") or "").strip():
            found.append(f"{name} must be an object with a change")
            continue
        change = squashed(entry["change"])
        if entry.get("kind") not in UNTESTED_KINDS:
            found.append(f"{name}: kind must be one of {', '.join(UNTESTED_KINDS)}")
        reason = entry.get("reason")
        if not (isinstance(reason, str) and reason.strip()):
            found.append(f"{name}: reason must say why the change is untested")
        if changes and change not in changes:
            found.append(
                f"{name}: change {entry['change']!r} is not a test_worthy_changes "
                "description; copy it word for word"
            )
        removed.append(change)
    found += [
        f"untested_changes: {change!r} has more than one entry"
        for change in sorted(set(removed))
        if removed.count(change) > 1
    ]
    return found, removed


def coverage_problems(plan: dict, pr_context: dict | None) -> list[str]:
    changes = analysed_changes(pr_context)
    coverage = plan.get("coverage")
    found, removed = untested_problems(plan, changes)
    if coverage is None and not changes and not removed:
        return found
    if coverage is None and removed:
        coverage = []
    if not isinstance(coverage, list):
        return found + ["coverage must list each of pr_analysis.test_worthy_changes"]
    covered, accounted = set(), []
    id_counts: dict[str, int] = {}
    for index, scenario in enumerate(plan.get("scenarios") or []):
        if not isinstance(scenario, dict):
            continue
        sid = scenario.get("id")
        if isinstance(sid, str) and sid.strip():
            id_counts[sid] = id_counts.get(sid, 0) + 1
        else:
            found.append(f"scenarios[{index}] must have a non-empty string id")
    found += [
        f"{sid}: more than one scenario has this id"
        for sid in id_counts
        if id_counts[sid] > 1
    ]
    scenario_ids = set(id_counts)
    for index, entry in enumerate(coverage):
        name = f"coverage[{index}]"
        if not isinstance(entry, dict) or not str(entry.get("change") or "").strip():
            found.append(f"{name} must be an object with a change")
            continue
        change = squashed(entry["change"])
        accounted.append(change)
        if change in removed:
            found.append(
                f"{name}: {entry['change']!r} is also in untested_changes; "
                "list it in only one place"
            )
        if changes and change not in changes:
            found.append(
                f"{name}: change {entry['change']!r} is not a test_worthy_changes "
                "description; copy it word for word"
            )
        scenarios = entry.get("scenarios")
        if "deferred" in entry:
            found.append(
                f"{name}: deferred is not a state; cover it with a blocked scenario"
            )
        elif not (
            isinstance(scenarios, list)
            and scenarios
            and all(isinstance(sid, str) for sid in scenarios)
        ):
            found.append(f"{name}: scenarios must list scenario ids")
        else:
            found += [
                f"{name}: scenario {sid!r} is not in the plan"
                for sid in scenarios
                if sid not in scenario_ids
            ]
            covered.update(scenarios)
    found += [
        f"coverage has no entry for test_worthy_changes {change!r}"
        for change in changes
        if change not in accounted and change not in removed
    ]
    found += [
        f"coverage: {change!r} has more than one entry"
        for change in sorted(set(accounted))
        if accounted.count(change) > 1
    ]
    found += [
        f"{sid}: covers no change in coverage; tie it to a change or drop it"
        for sid in sorted(scenario_ids - covered)
    ]
    return found


def scenario_problems(
    name: str, scenario: dict, plan_app, seeded: bool = False
) -> list[str]:
    found = []
    reason = scenario.get("blocked_reason", "set")
    if not (isinstance(reason, str) and reason.strip()):
        found.append(f"{name}: blocked_reason must say why; leave it out or fix it")
    for field, pattern in SCENARIO_FIELDS.items():
        if field not in scenario:
            continue
        value = scenario[field]
        if not (isinstance(value, str) and pattern.fullmatch(value)):
            found.append(f"{name}: {field} is {value!r}; leave it out or fix it")
    if "required_apps" in scenario:
        found += required_apps_problems(name, scenario, plan_app)
    cases = scenario.get("spec_case_ids")
    if "spec_case_ids" in scenario and not (
        isinstance(cases, list)
        and cases
        and all(isinstance(case, str) and case.strip() for case in cases)
    ):
        found.append(
            f"{name}: spec_case_ids is {cases!r}; leave it out or list the spec IDs"
        )
    found += step_problems(name, scenario, seeded)
    return found


def problems(plan: dict, pr_context: dict | None = None) -> list[str]:
    found = []
    if "deferred_scenarios" in plan:
        found.append(
            "deferred_scenarios is not a state; give each one a scenario with blocked_reason"
        )
    for index, scenario in enumerate(plan.get("scenarios") or []):
        if not isinstance(scenario, dict):
            found.append(f"scenarios[{index}] must be an object")
            continue
        name = scenario.get("id") or f"scenarios[{index}]"
        found += scenario_problems(name, scenario, plan.get("app"))
    if not plan.get("scenarios"):
        changes = analysed_changes(pr_context)
        removed = set(untested_problems(plan, changes)[1])
        if not changes or any(change not in removed for change in changes):
            found.append(
                "scenarios may be empty only when pr_context.json lists "
                "test_worthy_changes and every one is listed in untested_changes"
            )
    return found + coverage_problems(plan, pr_context)


def write_atomically(path: Path, value: dict) -> None:
    mode = path.stat().st_mode if path.exists() else 0o644
    fd, tmp_name = tempfile.mkstemp(
        dir=path.parent, prefix=f".{path.name}.", suffix=".tmp"
    )
    os.fchmod(fd, mode)
    with os.fdopen(fd, "w") as f:
        f.write(json.dumps(value, indent=2))
    os.replace(tmp_name, path)


def write_scenario_patch(path: Path, seeded: bool = False) -> None:
    patch = json.load(sys.stdin)
    if isinstance(patch, dict) and set(patch) == {"scenario"}:
        patch = patch["scenario"]
    if not isinstance(patch, dict):
        sys.exit("scenario patch must be a JSON object or {'scenario': {...}}")
    name = patch.get("id")
    found = []
    if not (isinstance(name, str) and name.strip()):
        found.append("scenario patch must have a non-empty string id")
        name = "scenario patch"
    plan_app = None
    for sibling in ("test_plan.json", "draft_test_plan.json"):
        plan_path = path.with_name(sibling)
        if not plan_path.is_file():
            continue
        try:
            candidate = json.loads(plan_path.read_text()).get("app")
        except (ValueError, AttributeError):
            continue
        if isinstance(candidate, str) and candidate.strip():
            plan_app = candidate
            break
    if plan_app is None and "app" not in patch:
        found.append(
            "cannot tell the scenario's app: it has no app and neither test_plan.json "
            "nor draft_test_plan.json beside the patch gives one"
        )
    found += scenario_problems(name, patch, plan_app, seeded)
    if found:
        sys.exit(
            "scenario patch is invalid:\n" + "\n".join(f"- {item}" for item in found)
        )
    write_atomically(path, patch)
    print("WROTE", path, "scenario patch", patch["id"])


def main() -> None:
    if "--scenario-patch" in sys.argv[1:]:
        args = sys.argv[1:]
        seeded = args[-1:] == ["--seeded-steps"]
        if seeded:
            args = args[:-1]
        if len(args) != 2 or args[0] != "--scenario-patch" or args[1].startswith("-"):
            sys.exit(
                "usage: write_test_plan.py --scenario-patch "
                "<dir>/revised_scenario.json [--seeded-steps]"
            )
        write_scenario_patch(Path(args[1]), seeded)
        return
    if len(sys.argv) != 2:
        sys.exit("usage: write_test_plan.py <path-to-test_plan.json>")
    path = Path(sys.argv[1])
    plan = json.load(sys.stdin)
    if not isinstance(plan, dict) or "scenarios" not in plan:
        sys.exit("test_plan must be a JSON object with a 'scenarios' field")
    ctx_path = path.with_name("pr_context.json")
    ctx = json.loads(ctx_path.read_text()) if ctx_path.is_file() else None
    found = problems(plan, ctx)
    if found:
        sys.exit("test_plan is invalid:\n" + "\n".join(f"- {item}" for item in found))
    now = datetime.datetime.now(datetime.timezone.utc)
    plan["generated_at"] = now.strftime("%Y-%m-%dT%H:%M:%SZ")
    if ctx:
        start = ctx.get("timestamp")
        if start:
            started = datetime.datetime.fromisoformat(start.replace("Z", "+00:00"))
            if started.tzinfo is None:
                started = started.replace(tzinfo=datetime.timezone.utc)
            plan["generation_duration_seconds"] = max(
                0, int((now - started).total_seconds())
            )
    write_atomically(path, plan)
    print(
        "WROTE",
        path,
        len(plan["scenarios"]),
        "scenarios",
        plan.get("generation_duration_seconds"),
        "s",
    )
    if not plan["scenarios"]:
        print("PLAN_SKIPPED no testable changes")


if __name__ == "__main__":
    main()
