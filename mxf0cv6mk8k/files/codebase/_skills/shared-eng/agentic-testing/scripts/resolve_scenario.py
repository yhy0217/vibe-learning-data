#!/usr/bin/env python3
"""Resolve the one scenario an Execute run tests into a ready-to-run resolved.json.

Usage:
  resolve_scenario.py --run-context-uri <s3://.../run.json> --scenario-id <id>
                      --platform web|mobile [--critique-verdict-uri <uri>]
                      [--seeded-override-uri <uri>] [--start-attempt <n>]
                      [--allow-internal-retry true|false] [--work-dir <dir>]

It fetches run.json, test_plan.json, the optional Critique verdict, and the seeded
file, merges them, and writes `<work dir>/attempt-<attempt>/resolved.json`, whose
path it prints. Everything else follows from the verdict: the scenario is its
`revised_scenario`, else the one the run it reviewed used, else the plan entry; a
seed-mode verdict, or one with `needs_reseed: true`, requires
`<id>_seeded_scenario_critique_reseed_<mode>.json`, named by the verdict's `mode`;
any other execute-mode verdict loads the seeded file the run it reviewed loaded; an
execute-mode verdict starts at its `prior_last_attempt + 1` with no internal retry.
The last three flags override those values for replays and tests only. `status` is
`ready`, or `blocked` with the verdict-semantics `reason`, `blocked_by`, and
`message`. It exits 0 whenever resolved.json is written.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import sys
from pathlib import Path
from typing import Any, Callable

SETUP_RUN = Path(__file__).resolve().with_name("setup_run.py")
SEEDED_FIELDS = ("setting_overrides", "steps")
WEB_PR_LOCALES = ("en", "en_US")
RESOLVED = "resolved.json"
SEEDED_SUFFIX = "_seeded_scenario.json"
RESEED_INFIX = "_seeded_scenario_critique_reseed_"
VERDICT_SCHEMA = 2
RERUN_DECISIONS = ("reseed", "patch_plan")

Download = Callable[[str, Path], None]


class Blocked(Exception):
    def __init__(self, reason: str, blocked_by: str, message: str):
        super().__init__(message)
        self.reason = reason
        self.blocked_by = blocked_by
        self.message = message


def load_setup_run():
    spec = importlib.util.spec_from_file_location("setup_run", SETUP_RUN)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def setup_block(message: str) -> Blocked:
    return Blocked("setup", "infra", message)


def seed_block(message: str) -> Blocked:
    return Blocked("seed_failed", "data_seeder", message)


def fetch_json(download: Download, uri: str, path: Path, what: str) -> Any:
    try:
        download(uri, path)
        return json.loads(path.read_text())
    except (ValueError, OSError, SystemExit) as error:
        raise setup_block(
            f"Execute could not read the {what} at {uri}: {error}"
        ) from error


def plan_entry(plan: Any, scenario_id: str) -> dict:
    scenarios = plan.get("scenarios") if isinstance(plan, dict) else None
    for entry in scenarios if isinstance(scenarios, list) else []:
        if isinstance(entry, dict) and entry.get("id") == scenario_id:
            return entry
    raise setup_block(f"Scenario {scenario_id} is not in test_plan.json.")


def check_verdict(verdict: Any, scenario_id: str) -> dict:
    """Return a verdict that can drive a rerun of `scenario_id`; block otherwise."""
    if not isinstance(verdict, dict):
        raise setup_block("The Critique verdict is not a JSON object.")
    problems = []
    if verdict.get("schema_version") != VERDICT_SCHEMA:
        problems.append(f"schema_version is not {VERDICT_SCHEMA}")
    if verdict.get("mode") not in ("seed", "execute"):
        problems.append("mode is not seed or execute")
    if verdict.get("scenario_id") != scenario_id:
        problems.append(f"scenario_id is not {scenario_id}")
    if verdict.get("decision") not in RERUN_DECISIONS:
        problems.append("decision is not reseed or patch_plan")
    if problems:
        raise setup_block(
            f"The Critique verdict cannot drive a rerun: {'; '.join(problems)}."
        )
    return verdict


def load_verdict(
    download: Download, uri: str, work_dir: Path, scenario_id: str
) -> dict:
    verdict = fetch_json(
        download, uri, work_dir / "critique_verdict.json", "Critique verdict"
    )
    return check_verdict(verdict, scenario_id)


def reseed_name(scenario_id: str, mode: str) -> str:
    """The seeded file a `Seed (rerun)` writes for a verdict of this `mode`."""
    return f"{scenario_id}{RESEED_INFIX}{mode}.json"


def prior_attempt(verdict: dict) -> int:
    prior = verdict.get("prior_last_attempt")
    if isinstance(prior, bool) or not isinstance(prior, int) or prior < 1:
        raise setup_block("The execute Critique verdict has no prior_last_attempt.")
    return prior


class ReviewedRun:
    """The Execute run an execute verdict reviewed, read only when a rerun needs it.

    That run is the scenario's first Execute, which may follow a seed verdict's
    `Seed (rerun)`. Its result.json sits in the verdict's `prior_last_attempt` and
    names its resolved.json, which records the seeded file and the verdict it used.
    """

    def __init__(
        self,
        download: Download,
        context: dict,
        verdict: dict,
        scenario_id: str,
        work_dir: Path,
    ):
        self.download = download
        self.context = context
        self.verdict = verdict
        self.scenario_id = scenario_id
        self.work_dir = work_dir / "reviewed"
        self._resolved: dict | None = None

    def resolved(self) -> dict:
        if self._resolved is None:
            prefix = self.context.get("resources_prefix")
            if not isinstance(prefix, str) or not prefix.strip("/"):
                raise setup_block("run.json has no resources_prefix.")
            self.work_dir.mkdir(parents=True, exist_ok=True)
            result_uri = (
                f"{prefix.rstrip('/')}/execute/{self.scenario_id}"
                f"/attempt-{prior_attempt(self.verdict)}/result.json"
            )
            result = fetch_json(
                self.download,
                result_uri,
                self.work_dir / "result.json",
                "reviewed Execute result",
            )
            uri = result.get("resolved_uri") if isinstance(result, dict) else None
            if not isinstance(uri, str) or not uri:
                raise setup_block(
                    f"The reviewed Execute result at {result_uri} names no resolved_uri."
                )
            resolved = fetch_json(
                self.download, uri, self.work_dir / RESOLVED, "reviewed resolved.json"
            )
            if not isinstance(resolved, dict):
                raise setup_block(
                    f"The reviewed resolved.json at {uri} is not an object."
                )
            self._resolved = resolved
        return self._resolved

    def revised_scenario(self) -> Any:
        """The `revised_scenario` of the seed verdict behind the reviewed run, or None."""
        uri = self.resolved().get("critique_verdict_uri")
        if not uri:
            return None
        verdict = load_verdict(self.download, uri, self.work_dir, self.scenario_id)
        if verdict.get("mode") != "seed":
            raise setup_block(
                "The run the execute verdict reviewed was an Execute (rerun), "
                "and a rerun is never critiqued."
            )
        return verdict.get("revised_scenario")

    def seeded_uri(self, run_prefix: str) -> str:
        uri = self.resolved().get("seeded_uri")
        allowed = {
            f"{run_prefix}/{self.scenario_id}{SEEDED_SUFFIX}",
            f"{run_prefix}/{reseed_name(self.scenario_id, 'seed')}",
        }
        if uri not in allowed:
            raise setup_block(
                f"The reviewed run loaded {uri!r}, not this run's original or "
                "seed-mode reseed file."
            )
        return uri


def verdict_scenario(
    verdict: dict | None,
    plan: Any,
    scenario_id: str,
    reviewed: ReviewedRun | None = None,
) -> tuple[dict, str]:
    """The scenario to run and where it came from: `revised_scenario` or `plan`.

    An execute verdict without a `revised_scenario` keeps the one the seed verdict
    behind the reviewed run wrote, so a rerun never drops an earlier patch.
    """
    revised = verdict.get("revised_scenario") if verdict else None
    if revised is None and reviewed is not None:
        revised = reviewed.revised_scenario()
    if revised is None:
        return plan_entry(plan, scenario_id), "plan"
    if not isinstance(revised, dict) or revised.get("id") != scenario_id:
        raise setup_block(
            f"The Critique verdict's revised_scenario is not a scenario object for {scenario_id}."
        )
    return revised, "revised_scenario"


def reviewed_run(
    download: Download,
    context: dict,
    verdict: dict | None,
    scenario_id: str,
    work_dir: Path,
) -> ReviewedRun | None:
    if not verdict or verdict.get("mode") != "execute":
        return None
    return ReviewedRun(download, context, verdict, scenario_id, work_dir)


def needs_reseed_file(verdict: dict | None) -> bool:
    return bool(verdict) and (
        verdict.get("mode") == "seed" or verdict.get("needs_reseed") is True
    )


def rerun_settings(verdict: dict | None) -> tuple[int, bool]:
    """The start attempt and internal-retry flag a verdict implies.

    Only an execute-mode verdict changes them; a seed-mode verdict changes the seed.
    """
    if not verdict or verdict.get("mode") != "execute":
        return 1, True
    return prior_attempt(verdict) + 1, False


def check_seeded(seeded: Any) -> dict:
    if not isinstance(seeded, dict):
        raise seed_block("The seeded file does not hold a JSON object.")
    status = seeded.get("seeded_data_status")
    status = status if isinstance(status, dict) else {}
    if status.get("status") != "created":
        blocked_by = status.get("blocked_by") or "data_seeder"
        reason = status.get("blocked_cause") or "seed_failed"
        raise Blocked(
            reason,
            blocked_by,
            f"Data seeding did not create this scenario's data (status {status.get('status')!r}).",
        )
    unsatisfied = [
        row.get("requirement")
        for row in status.get("requirements") or []
        if isinstance(row, dict) and row.get("status") == "unsatisfied"
    ]
    if unsatisfied:
        raise seed_block(
            f"Data seeding left a requirement unsatisfied: {unsatisfied[0]}"
        )
    return seeded


def check_locale(scenario: dict, platform: str, run_type: Any) -> None:
    locale = scenario.get("locale")
    if not locale:
        return
    if platform == "mobile":
        raise Blocked(
            "missing_localization",
            "scenario",
            f"The mobile drivers cannot switch the app's language to {locale}.",
        )
    if run_type == "PR" and locale not in WEB_PR_LOCALES:
        raise Blocked("missing_localization", "scenario", "missing localization build")


def resolve(
    context: dict,
    scenario_id: str,
    platform: str,
    download: Download,
    work_dir: Path,
    verdict: dict | None = None,
    seeded_override_uri: str | None = None,
    allow_internal_retry: bool = True,
) -> dict:
    """Return the scenario fields of resolved.json; raise Blocked for a generic block.

    The scenario is the verdict's `revised_scenario` as-is when it has one, else the
    plan entry, so its plan-level fields (entry_state, entry_route, viewport,
    viewport_dimensions, locale, country, mutates, required_apps) come from it; the
    seeded scenario's setting_overrides and steps replace the plan's.
    """
    plan = fetch_json(
        download, context["plan_uri"], work_dir / "test_plan.json", "test plan"
    )
    reviewed = reviewed_run(download, context, verdict, scenario_id, work_dir)
    scenario, source = verdict_scenario(verdict, plan, scenario_id, reviewed)
    scenario = dict(scenario)
    seeded_data, seeded_uri = None, None
    if scenario.get("data"):
        reseed = needs_reseed_file(verdict)
        run_prefix = context["run_prefix"].rstrip("/")
        if seeded_override_uri:
            source_uri = seeded_override_uri
        elif reseed:
            source_uri = f"{run_prefix}/{reseed_name(scenario_id, verdict['mode'])}"
        elif reviewed is not None:
            source_uri = reviewed.seeded_uri(run_prefix)
        else:
            source_uri = f"{run_prefix}/{scenario_id}{SEEDED_SUFFIX}"
        try:
            download(source_uri, work_dir / "seeded.json")
            seeded = json.loads((work_dir / "seeded.json").read_text())
        except (ValueError, OSError, SystemExit) as error:
            if reseed and not seeded_override_uri:
                raise setup_block(
                    f"The Critique verdict requires the reseed file at {source_uri}, "
                    f"and it did not download: {error}. A reseed never falls back "
                    "to the original seed."
                ) from error
            raise seed_block(
                f"The seeded file at {source_uri} is missing: {error}"
            ) from error
        seeded = check_seeded(seeded)
        seeded_uri = source_uri
        rewritten = seeded.get("scenario")
        # A reseed seeds from the scenario this run uses, so its steps win: this
        # verdict's reseed file, or the seed reseed file behind an inherited seed
        # patch. Any other seeded file predates a revised scenario and adds only
        # its data.
        name = source_uri.rsplit("/", 1)[-1]
        inherited = source == "revised_scenario" and not verdict.get("revised_scenario")
        reseeded = bool(verdict) and (
            name == reseed_name(scenario_id, verdict["mode"])
            or (inherited and name == reseed_name(scenario_id, "seed"))
        )
        if isinstance(rewritten, dict) and (source == "plan" or reseeded):
            scenario.update(
                {
                    field: rewritten[field]
                    for field in SEEDED_FIELDS
                    if field in rewritten
                }
            )
        seeded_data = seeded.get("seeded_data")
    check_locale(scenario, platform, context.get("run_type"))
    return {
        "scenario": scenario,
        "scenario_source": source,
        "seeded_uri": seeded_uri,
        "seeded_data": seeded_data,
        "app": scenario.get("app") or plan.get("app"),
        "plan_summary": plan.get("plan_summary"),
        "retry_allowed": allow_internal_retry and scenario.get("mutates") is False,
    }


def run_settings(context: dict, scenario_id: str, start_attempt: int | None) -> dict:
    """`start_attempt` is None when it is unknown; then nothing may be uploaded."""
    timeouts = context.get("timeouts_minutes")
    prefix = context.get("resources_prefix")
    upload_prefix = (
        f"{prefix.rstrip('/')}/execute/{scenario_id}/attempt-{start_attempt}/"
        if prefix and start_attempt
        else None
    )
    return {
        "run_type": context.get("run_type"),
        "timeout_minutes": (
            timeouts.get("execute") if isinstance(timeouts, dict) else None
        ),
        "attempt": start_attempt,
        "upload_prefix": upload_prefix,
        "result_uri": f"{upload_prefix}result.json" if upload_prefix else None,
        "resolved_uri": f"{upload_prefix}{RESOLVED}" if upload_prefix else None,
    }


def build(
    context: dict | None,
    scenario_id: str,
    platform: str,
    download: Download,
    work_dir: Path,
    critique_verdict_uri: str | None = None,
    seeded_override_uri: str | None = None,
    start_attempt: int | None = None,
    allow_internal_retry: bool | None = None,
    fetch_error: str | None = None,
) -> dict:
    """Return resolved.json's contents. The three overrides win when given.

    Until a supplied verdict is read, the start attempt is unknown, so a block before
    then has no upload prefix: guessing attempt 1 would overwrite the first run's
    write-once result.
    """
    known = start_attempt or (None if critique_verdict_uri else 1)
    resolved: dict[str, Any] = {
        "status": "ready",
        "reason": None,
        "blocked_by": None,
        "message": None,
        "scenario_id": scenario_id,
        **run_settings(context or {}, scenario_id, known),
        "critique_verdict_uri": critique_verdict_uri,
        "scenario_source": None,
        "seeded_uri": None,
        "scenario": None,
        "seeded_data": None,
        "app": None,
        "plan_summary": None,
        "retry_allowed": False,
    }
    try:
        if context is None:
            raise setup_block(f"Execute could not read run.json: {fetch_error}")
        verdict = (
            load_verdict(download, critique_verdict_uri, work_dir, scenario_id)
            if critique_verdict_uri
            else None
        )
        derived_attempt, derived_retry = rerun_settings(verdict)
        resolved.update(
            run_settings(context, scenario_id, start_attempt or derived_attempt)
        )
        resolved.update(
            resolve(
                context,
                scenario_id,
                platform,
                download,
                work_dir,
                verdict,
                seeded_override_uri,
                derived_retry if allow_internal_retry is None else allow_internal_retry,
            )
        )
    except Blocked as block:
        resolved.update(
            status="blocked",
            reason=block.reason,
            blocked_by=block.blocked_by,
            message=block.message,
            retry_allowed=False,
        )
    return resolved


def flag(value: str) -> bool:
    if value not in ("true", "false"):
        raise argparse.ArgumentTypeError("must be true or false")
    return value == "true"


def attempt(value: str) -> int:
    number = int(value)
    if number < 1:
        raise argparse.ArgumentTypeError("must be 1 or more")
    return number


def parser() -> argparse.ArgumentParser:
    root = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    root.add_argument("--run-context-uri", required=True)
    root.add_argument("--scenario-id", required=True)
    root.add_argument("--platform", choices=("web", "mobile"), required=True)
    root.add_argument("--critique-verdict-uri")
    root.add_argument("--seeded-override-uri")
    root.add_argument("--start-attempt", type=attempt)
    root.add_argument("--allow-internal-retry", type=flag)
    root.add_argument("--work-dir")
    return root


def main(argv: list[str] | None = None) -> int:
    args = parser().parse_args(argv)
    setup_run = load_setup_run()
    context, fetch_error = None, None
    try:
        run_id = setup_run.run_id_from(os.environ)
        run_json = setup_run.fetch(os.environ, args.run_context_uri, [])[0]
        context = json.loads(run_json.read_text())
    except (ValueError, OSError) as error:
        fetch_error = str(error)
        run_id = os.environ.get("RUN_ID", "run")
    work_dir = Path(
        args.work_dir or setup_run.default_run_dir(run_id) / args.scenario_id
    )
    work_dir.mkdir(parents=True, exist_ok=True)
    resolved = build(
        context,
        args.scenario_id,
        args.platform,
        setup_run.download,
        work_dir,
        args.critique_verdict_uri,
        args.seeded_override_uri,
        args.start_attempt,
        args.allow_internal_retry,
        fetch_error,
    )
    out = work_dir / f"attempt-{resolved['attempt'] or 1}" / RESOLVED
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(resolved, indent=2) + "\n")
    print(out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
