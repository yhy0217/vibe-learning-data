import json
import re
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MERGE_SCRIPT = ROOT / "scripts" / "merge_test_run.py"
PLATFORMS = sorted((ROOT / "platforms").glob("*.md"))
COMPLETE_PLATFORMS = [path for path in PLATFORMS if path.stem != "web"]
WEB_PLATFORM = ROOT / "platforms" / "web.md"
WEB_SECTIONS = ("Values", "Plan", "Build", "Execute inputs")
WEB_VALUES = (
    "Repository",
    "Checkout",
    "S3 run prefix",
    "Research agent",
    "Research skill",
    "Plan skill",
    "Report skill",
    "Build agent",
    "Seed agent",
    "Critique agent",
    "Seed skill",
    "Client",
    "Seed environment",
    "Execute agent",
    "Execute skill",
    "Group agent",
    "Group skill",
)
WEB_AGENTS = {
    "Research agent": "Agentic Testing Research Agent",
    "Build agent": "Agentic Testing Web Build Agent",
    "Seed agent": "Agentic Testing Seed Agent",
    "Critique agent": "Agentic Testing Critique Agent",
    "Execute agent": "Agentic Testing Web Execute Agent",
}
PIPELINE_SKILL = ROOT / "skills" / "agentic-testing-orchestrator" / "SKILL.md"
PIPELINE_METRICS = (
    ROOT / "skills" / "agentic-testing-orchestrator" / "references" / "metrics.md"
)
HANDOFF = ROOT / "references" / "handoff.md"
VERDICTS = ROOT / "references" / "verdict-semantics.md"
SEED_SKILL = ROOT / "skills" / "agentic-testing-seed" / "SKILL.md"
PLAN_SKILL = ROOT / "skills" / "agentic-testing-test-case-generator" / "SKILL.md"
LINK_ENTRY = PLAN_SKILL.parent / "references" / "link-entry.md"
PLAN_PR_REFERENCE = PLAN_SKILL.parent / "references" / "pr.md"
PR_ANALYSIS_SKILL = (
    ROOT / "skills" / "agentic-testing-research" / "references" / "pr.md"
)
IOS_BUILD_SKILL_DIR = ROOT / "skills" / "agentic-testing-build-ios"
IOS_BUILD_SCRIPT = IOS_BUILD_SKILL_DIR / "scripts" / "sim-build-prerelease.sh"
IOS_DRIVER = ROOT / "skills" / "agentic-testing-execute-mobile" / "drivers" / "ios.md"
MOBILE_APPS = ("retailer", "brand")

SECTIONS = ("Values", "Host", "Plan", "Build", "Execute inputs")
VALUES = (
    "Repository",
    "Checkout",
    "S3 run prefix",
    "Research agent",
    "Plan skill",
    "Report skill",
    "Build agent",
    "Seed agent",
    "Critique agent",
    "Client",
    "Seed environment",
    "Execute agent",
    "Group agent",
    "Group skill",
    "Build artifact",
)
PLAN_VALUES = (
    "Apps",
    "PR context command",
    "Plan folder command",
    "Plan file",
    "Code search guide",
    "Theme",
    "Entry route",
    "Locales",
    "Timing",
)
# Plan rows only the mobile platform files have: web does not change the network,
# and its viewports cover screen size.
MOBILE_PLAN_VALUES = ("Network", "Screen size")
# A Plan row only the web platform file has: it starts one server per scenario, and the
# scenario names the apps that server runs.
WEB_PLAN_VALUES = ("Required apps",)


def squashed(text):
    return re.sub(r"\s+", " ", text)


def pipeline_stage(stage):
    text = squashed(PIPELINE_SKILL.read_text())
    return text.split(f"Stage: {stage}", 1)[1].split("Stage:", 1)[0]


def sections(text):
    found = {}
    current = None
    for line in text.splitlines():
        heading = re.fullmatch(r"## (.+)", line)
        if heading:
            current = heading.group(1).strip()
            found[current] = []
        elif current:
            found[current].append(line)
    return {name: "\n".join(lines).strip() for name, lines in found.items()}


def table_rows(section_text):
    rows = []
    for line in section_text.splitlines():
        if not line.startswith("|"):
            continue
        cells = [cell.strip().strip("`") for cell in line.strip().strip("|").split("|")]
        if all(set(cell) <= {"-", " "} for cell in cells):
            continue
        rows.append(cells)
    return rows


def values_table(section_text):
    rows = {}
    for line in section_text.splitlines():
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        if len(cells) != 2 or set(cells[0]) <= {"-", " "} or cells[0] == "Field":
            continue
        rows[cells[0]] = cells[1].strip("`")
    return rows


class PlatformFileTests(unittest.TestCase):
    def test_there_is_a_platform_file_for_each_platform(self):
        self.assertEqual(
            ["android.md", "ios.md", "web.md"], [path.name for path in PLATFORMS]
        )

    def test_every_platform_file_has_every_section(self):
        for path in COMPLETE_PLATFORMS:
            with self.subTest(platform=path.name):
                found = sections(path.read_text())
                self.assertEqual(list(SECTIONS), list(found))
                for name in SECTIONS:
                    self.assertTrue(found[name], f"{name} is empty")

    def test_every_platform_file_has_every_value(self):
        for path in COMPLETE_PLATFORMS:
            with self.subTest(platform=path.name):
                rows = values_table(sections(path.read_text())["Values"])
                self.assertEqual(sorted(VALUES), sorted(rows))
                for field, value in rows.items():
                    self.assertTrue(value, f"{field} is empty")

    def test_logged_out_reach_lives_in_one_shared_file(self):
        for path in PLATFORMS:
            with self.subTest(platform=path.name):
                self.assertNotIn("Logged-out reach", path.read_text())
        shared = (ROOT / "references" / "skip-seeding.md").read_text()
        for row in ("| Android, iOS ", "| Web "):
            self.assertIn(row, shared)

    def test_values_have_the_shape_the_pipeline_expects(self):
        for path in COMPLETE_PLATFORMS:
            with self.subTest(platform=path.name):
                rows = values_table(sections(path.read_text())["Values"])
                self.assertRegex(rows["Repository"], r"^Faire/[a-z-]+$")
                self.assertTrue(rows["Checkout"].startswith("<workspace_root>/"))
                self.assertRegex(
                    rows["S3 run prefix"],
                    r"^s3://faire-us-east-1-tools2-e2e-data/test-artifacts/([a-z]+-PR_<PR>|[a-z]+)/<run_id>$",
                )
                self.assertEqual(
                    "shared-eng/agentic-testing/skills/"
                    "agentic-testing-test-case-generator/SKILL.md",
                    rows["Plan skill"],
                )
                self.assertEqual(
                    "shared-eng/agentic-testing/skills/agentic-testing-report/SKILL.md",
                    rows["Report skill"],
                )
                for field in (
                    "Research agent",
                    "Build agent",
                    "Seed agent",
                    "Execute agent",
                    "Group agent",
                ):
                    self.assertRegex(rows[field], r"^Agentic Testing .+ Agent$")
                self.assertEqual(
                    "shared-eng/agentic-testing/skills/agentic-testing-group-failures/SKILL.md",
                    rows["Group skill"],
                )
                self.assertIn(rows["Seed environment"], ("prerelease", "new_staging"))
                self.assertTrue(
                    rows["Build artifact"].startswith("<resources_prefix>/build/")
                )

    def test_every_platform_file_has_every_plan_value(self):
        for path in COMPLETE_PLATFORMS:
            with self.subTest(platform=path.name):
                rows = values_table(sections(path.read_text())["Plan"])
                self.assertEqual(sorted(PLAN_VALUES + MOBILE_PLAN_VALUES), sorted(rows))
                for field, value in rows.items():
                    self.assertTrue(value, f"{field} is empty")
                for field in ("Code search guide",):
                    self.assertRegex(
                        rows[field],
                        r"^shared-eng/agentic-testing/skills/[a-z-]+/[a-zA-Z/-]+\.md$",
                    )
                    path_in_repo = rows[field].removeprefix("shared-eng/")
                    self.assertTrue((ROOT.parent / path_in_repo).is_file(), field)

    def test_every_platform_field_the_shared_docs_name_exists(self):
        known = set(SECTIONS) | set(VALUES) | set(WEB_VALUES)
        for doc in (PIPELINE_SKILL, HANDOFF):
            with self.subTest(doc=doc.name):
                named = set(re.findall(r"\*\*([A-Z][^*]+)\*\*", doc.read_text()))
                self.assertTrue(named, f"{doc.name} names no platform fields")
                self.assertLessEqual(
                    named, known, f"unknown fields: {sorted(named - known)}"
                )


class MobileAppTests(unittest.TestCase):
    def test_every_mobile_platform_plans_and_builds_both_apps(self):
        for path in COMPLETE_PLATFORMS:
            with self.subTest(platform=path.name):
                found = sections(path.read_text())
                apps = values_table(found["Plan"])["Apps"]
                for app in MOBILE_APPS:
                    self.assertRegex(apps, rf"\b{app}\b")
                self.assertNotIn("deferred_scenarios", apps)
                self.assertIn("<app>", values_table(found["Values"])["Build artifact"])
                build = re.sub(r"\s+", " ", found["Build"])
                self.assertIn("one Build per target", build)
                self.assertIn("node `build:<app>`", build)
                self.assertNotRegex(build, r"(?i)refuse|never launch a brand")

    def test_android_writes_pr_context_with_the_shared_script(self):
        android = (ROOT / "platforms" / "android.md").read_text()
        rows = values_table(sections(android)["Plan"])
        for field in ("PR context command", "Plan folder command"):
            with self.subTest(field=field):
                self.assertIn("scripts/pr_context.py", rows[field])
                self.assertIn("--repo android", rows[field])
        self.assertNotIn(".agents/agents/scripts", android)

    def test_ios_build_skill_and_driver_agree_on_each_apps_values(self):
        build = sections((IOS_BUILD_SKILL_DIR / "SKILL.md").read_text())["Apps"]
        build_rows = {row[0]: row[1:] for row in table_rows(build)[1:]}
        self.assertEqual(sorted(MOBILE_APPS), sorted(build_rows))

        driver = sections(IOS_DRIVER.read_text())
        rows = table_rows(driver["Apps"])
        self.assertEqual(["Value", *MOBILE_APPS], rows[0])
        driver_rows = {row[0]: dict(zip(MOBILE_APPS, row[1:])) for row in rows[1:]}
        for app in MOBILE_APPS:
            with self.subTest(app=app):
                variant, bundle_id = build_rows[app]
                self.assertEqual(variant, driver_rows["Variant"][app])
                self.assertEqual(bundle_id, driver_rows["Bundle id"][app])
                self.assertEqual(
                    f"e2e/{app}/tests/subflows/", driver_rows["Subflow folder"][app]
                )
                self.assertEqual(
                    f"MAESTRO_{app.upper()}_1_EMAIL", driver_rows["Email var"][app]
                )
        self.assertIn("`retailer` and `brand`", driver["Gate"])
        self.assertNotRegex(IOS_DRIVER.read_text(), r"Brand is out of scope")

    def test_ios_build_script_refuses_an_unknown_app_before_building(self):
        for args in ([], ["shop"]):
            with self.subTest(args=args):
                result = subprocess.run(
                    ["bash", str(IOS_BUILD_SCRIPT), *args],
                    capture_output=True,
                    text=True,
                    check=False,
                )
                self.assertEqual(2, result.returncode, result.stderr)
                self.assertIn(
                    "usage: sim-build-prerelease.sh <retailer|brand>", result.stderr
                )
                self.assertEqual("", result.stdout)


class MultiAppTests(unittest.TestCase):
    GUIDES = ROOT / "skills" / "agentic-testing-research" / "references"

    def test_native_guides_say_which_app_a_surface_is_in(self):
        for name, paths in (
            ("android", ("`retailer/`", "`brand/`", "`faire/`")),
            ("ios", ("`Apps/Retailer/`", "`Apps/Brand/`", "`Modules/`")),
        ):
            with self.subTest(platform=name):
                apps = sections((self.GUIDES / f"code-search-{name}.md").read_text())[
                    "Apps"
                ]
                for path in paths:
                    self.assertIn(path, apps)

    def test_a_failed_build_for_another_app_blocks_only_its_scenarios(self):
        text = re.sub(r"\s+", " ", PIPELINE_SKILL.read_text())
        self.assertIn("one for another app blocks only the scenarios on that app", text)
        self.assertIn("Build for another app (that app's scenarios only", text)
        self.assertNotIn(
            "Any failed, blocked, or missing Build still stops the whole run", text
        )


class PipelineCompatibilityTests(unittest.TestCase):
    def test_plan_and_report_stay_coordinator_inline(self):
        text = re.sub(r"\s+", " ", PIPELINE_SKILL.read_text())
        for stage in ("Plan", "Report"):
            with self.subTest(stage=stage):
                stage_text = text.split(f"Stage: {stage}", 1)[1].split("Stage:", 1)[0]
                self.assertIn("Runs as: coordinator-inline", stage_text)
                self.assertIn("Subagent: none", stage_text)
                self.assertIn(f"Never launch a {stage} subagent", stage_text)

    def test_worker_stages_prefer_named_agents_and_fall_back_to_stage_skills(self):
        text = re.sub(r"\s+", " ", PIPELINE_SKILL.read_text())
        self.assertIn(
            "launch the platform file's named agent when it is available",
            text,
        )
        self.assertIn(
            "Otherwise launch a subagent that follows that agent's stage skill", text
        )
        self.assertIn(
            "For Research, Build, Seed, Execute, and Group, launch the platform file's named agent",
            text,
        )
        for stage in ("Research", "Build", "Seed", "Execute"):
            with self.subTest(stage=stage):
                self.assertIn(
                    f"**{stage} agent** when available; otherwise a subagent "
                    f"following the platform's {stage} stage skill",
                    text,
                )

    def test_group_runs_after_report_and_never_stops_the_run(self):
        text = re.sub(r"\s+", " ", PIPELINE_SKILL.read_text())
        stage = text.split("Stage: Group", 1)[1].split("Stage:", 1)[0]
        self.assertIn("Prerequisite: Report (stage 7) `passed`", stage)
        self.assertIn(
            "Group needs Report `passed` and, on a benchmark run, to be a requested stage",
            text,
        )
        self.assertIn("**Group agent** when available", stage)
        self.assertIn("and a Group's, which stops nothing", text)
        self.assertIn("- Group (its result is recorded;", text)

    def test_pipeline_keeps_unlimited_concurrency_and_existing_deadline(self):
        text = re.sub(r"\s+", " ", PIPELINE_SKILL.read_text())
        self.assertIn("has no concurrency cap for either stage", text)
        self.assertNotIn("concurrency limits configurable", text)
        self.assertIn(
            "require a persisted dependency map and one overall deadline", text
        )
        self.assertIn("If the overall deadline expires", text)

    def test_pipeline_uses_host_neutral_terms_and_unified_metrics(self):
        pipeline = PIPELINE_SKILL.read_text()
        self.assertNotRegex(pipeline, r"(?i)\b(warp|cursor|oz|android|ios|web)\b")
        self.assertIn("expected child run ID", pipeline)
        self.assertIn("--tag agent_version=unified", PIPELINE_METRICS.read_text())

    def test_rerun_instance_ids_name_the_verdict_mode(self):
        metrics = squashed(PIPELINE_METRICS.read_text())
        for needle in (
            "`seed_rerun:seed:<id>` or `seed_rerun:execute:<id>`",
            "`execute_rerun:execute:<id>`",
            "**Rerun instance id.** Does a rerun stage need an instance id? If yes,",
            "write `<slug>:<mode>:<scenario_id>`, with the `mode` of the verdict that drove it",
            "for a rerun, the driving verdict's `mode`, `scenario_id`, and `--tag trigger=critique`",
            "**First Execute after a reseed.**",
            "emit it as `execute` with instance `execute:<scenario_id>`, never as `execute_rerun`",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, metrics)
        for gone in ("`seed_rerun:<id>`", "`execute_rerun:<id>`"):
            self.assertNotIn(gone, metrics)

    def test_critique_metrics_tag_each_stage_decision(self):
        metrics = squashed(PIPELINE_METRICS.read_text())
        for needle in (
            "A `critique` `stage.completed` is exactly the `lifecycle_args` that "
            "`check_critique_verdict.py` prints",
            "Never assemble its outcome, reason, tags, or message by hand.",
            "A valid verdict's `reason` is Critique's category for the scenario, the most severe of its "
            "check categories. It is not the cause of `decision`.",
            "Its tags are `status`, `reached`, `critique_seed`, `critique_execute`,",
            "`critique_seed` and `critique_execute` are always sent",
            "Their values are `accept`, `relabel`, `patch_plan`, `reseed`, or `none`.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, metrics)
        for gone in (
            "rerun_stages",
            "retried",
            "`critique_decision`",
            "log `--attribute`s",
        ):
            self.assertNotIn(gone, metrics)
        self.assertIn(
            "a `critique` completion is what `check_critique_verdict.py` "
            "prints, each rerun stage tags `trigger=critique`, and after a valid "
            "`execute` verdict also run `scripts/emit_critique_checks.py` as its "
            '"Critique checks" says.',
            squashed(PIPELINE_SKILL.read_text()),
        )
        self.assertIn("## Critique checks", metrics)

    def test_a_stage_reason_for_a_scenario_result_is_the_scenario_reason(self):
        metrics = squashed(PIPELINE_METRICS.read_text())
        rule = metrics.split("**Stage reason for a scenario result.**", 1)[1]
        rule = rule.split(" - ", 1)[0]
        for needle in (
            "? If yes,",
            "`criteria_not_met` for an Execute with a failed check",
            "`seed_failed` or `missing_capability` for a blocked Seed",
            "only for a stage that returned no valid result",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, rule)

    def test_one_build_for_every_app_uses_node_build_with_no_app(self):
        build = pipeline_stage("Build")
        self.assertIn("`build` for a Build that covers every app", build)
        self.assertIn("A Build that covers every app has no `app`", build)
        self.assertIn("Supply each its `app`, `build:<app>`", build)
        web = squashed(sections(WEB_PLATFORM.read_text())["Build"])
        self.assertIn("node and metric instance `build`, with no `app`", web)

    def test_execute_gets_artifact_fields_only_when_the_build_result_has_them(self):
        execute = pipeline_stage("Execute")
        self.assertIn(
            "when the Build's result has them, its `artifact_url`, `sha256`, "
            "`size_bytes`, and `app_id`",
            execute,
        )
        web = squashed(sections(WEB_PLATFORM.read_text())["Execute inputs"])
        self.assertIn(
            "carries no `artifact_url`, `sha256`, `size_bytes`, or `app_id`", web
        )

    def test_a_platform_that_launches_no_build_counts_it_as_passed(self):
        build = pipeline_stage("Build")
        self.assertIn(
            "When it names none, Build counts as `passed` with no Build metrics",
            build,
        )

    def test_fallback_keeps_shared_stop_report_and_external_posting(self):
        text = re.sub(r"\s+", " ", PIPELINE_SKILL.read_text())
        for phrase in (
            "cancel or stop every non-terminal subagent",
            "Only the Pipeline comments on a PR run",
            "never post externally",
        ):
            self.assertIn(phrase, text)


class CritiqueLoopTests(unittest.TestCase):
    REFERENCE = (
        ROOT
        / "skills"
        / "agentic-testing-orchestrator"
        / "references"
        / "critique-rerun.md"
    )
    REPORT = ROOT / "skills" / "agentic-testing-report" / "SKILL.md"

    def test_critique_apply_defaults_to_false_and_gates_every_decision(self):
        for name in ("setup-pr.json", "setup-feature.json"):
            with self.subTest(setup=name):
                setup = json.loads((ROOT / "platforms" / name).read_text())
                self.assertIs(setup["critique_apply"], False)
        stage = self.stage()
        self.assertIn("**`critique_apply` in `run.json` gates every decision.**", stage)
        self.assertIn("the decision is applied as `accept`", stage)
        rules = squashed(self.REFERENCE.read_text())
        self.assertIn("**Apply only when `critique_apply` is `true`**", rules)
        self.assertIn("upload the Critique file and add it to `critique_uris`", rules)
        self.assertIn("`critique_apply`", squashed(HANDOFF.read_text()))

    def stage(self):
        text = squashed(PIPELINE_SKILL.read_text())
        return text.split("## Critique and rerun loop", 1)[1].split(
            "## Parallel execution", 1
        )[0]

    def loop(self):
        return self.stage() + " " + squashed(self.REFERENCE.read_text())

    def outcome_rows(self, heading):
        text = self.REFERENCE.read_text()
        section = text.split(heading, 1)[1].split("\n### ", 1)[0].split("\n## ", 1)[0]
        return [
            [cell.strip() for cell in line.strip().strip("|").split("|")]
            for line in section.splitlines()
            if line.startswith("|") and not set(line) <= {"|", "-", " "}
        ][1:]

    def test_skill_points_at_the_reference_and_stays_in_budget(self):
        stage = self.stage()
        self.assertIn("Read `references/critique-rerun.md` in full", stage)
        self.assertLessEqual(len(PIPELINE_SKILL.read_text().splitlines()), 500)

    def test_a_valid_rerun_runs_carry_passes(self):
        rules = squashed(self.REFERENCE.read_text())
        for needle in (
            "## Carried passes",
            "**Every valid rerun.**",
            "**Rerun metric.**",
            "**Rerun verdict wins.**",
            "**Text match.**",
            "**Blocked rerun.**",
            "**Message.**",
            "**Same prefix.**",
            "**Failed carry.**",
            "Whatever result a rerun Execute returns, after `carry_passes.py`, is final.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, rules)
        self.assertIn("carry_passes.py", self.stage())

    def test_execute_rerun_completes_after_carry_passes(self):
        metrics = squashed(PIPELINE_METRICS.read_text())
        self.assertIn("**`execute_rerun` after Carried passes.**", metrics)
        self.assertIn("emit its `completed` after `carry_passes.py`", metrics)
        self.assertIn("emit `execute_rerun` `completed` from it", self.stage())

    def test_only_critique_and_the_merge_read_carried_passes(self):
        allowed = {
            ROOT / "skills" / "agentic-testing-critique" / "SKILL.md",
            ROOT / "skills" / "agentic-testing-critique" / "references" / "execute.md",
            ROOT
            / "skills"
            / "agentic-testing-critique"
            / "scripts"
            / "critique_helpers.py",
            self.REFERENCE,
            ROOT / "scripts" / "carry_passes.py",
        }
        paths = [*ROOT.glob("skills/**/*.md"), *ROOT.glob("scripts/*.py")]
        readers = {path for path in paths if "carried_passes" in path.read_text()}
        self.assertEqual(set(), readers - allowed)
        self.assertIn("carried_passes", HANDOFF.read_text())

    def test_handoff_lists_the_carry_writer(self):
        handoff = squashed(HANDOFF.read_text())
        self.assertIn(
            "| `execute/<id>/attempt-<n>/result.execute.json` | `carry_passes.py` |",
            handoff,
        )
        self.assertIn("writes the merged result in its place, once", handoff)

    def test_critique_fails_open_to_accept(self):
        loop = self.loop()
        self.assertIn("Critique never breaks or blocks a run", loop)
        self.assertIn("run `scripts/check_critique_verdict.py`", loop)
        self.assertIn("apply only its `applied_decision`", loop)
        self.assertIn("Never run `critique_helpers.py validate`", loop)

    def test_seed_and_execute_critique_requests_list_sibling_seeded_uris(self):
        loop = self.loop()
        self.assertIn(
            "`retry_count` is `0`, with `plan_uri`, `scenario_id`, `seeded_uri`, "
            "and `sibling_seeded_uris`.",
            loop,
        )
        self.assertIn(
            "`execute_result_uri`, `execute_attempt_prefix`, and "
            "`sibling_seeded_uris`.",
            loop,
        )
        self.assertIn(
            "`sibling_seeded_uris` lists the `seeded_uri` of every other scenario "
            "whose Seed uploaded one in this run so far",
            loop,
        )

    def test_retry_count_is_the_cap_and_accept_launches_no_rerun(self):
        loop = self.loop()
        self.assertIn("**A rerun never re-enters Critique.**", loop)
        self.assertIn("`accept` and `relabel` launch no rerun, so it stays `0`", loop)
        self.assertNotIn("reuse_fixture", loop)
        self.assertNotIn(".reused.json", loop)
        self.assertIn(
            "If yes, set that stage's entry to `1`, even if the rerun fails", loop
        )

    def test_per_stage_rerun_rules_are_plain_questions(self):
        rules = self.REFERENCE.read_text()
        for title in (
            "**Reseed file.**",
            "**Seeded file without a reseed.**",
            "**`retry_count` is the cap, per stage.**",
            "**A rerun never re-enters Critique.**",
            "**The first Execute after a reseed is critiqued.**",
            "**A seed rerun feeds its Execute.**",
        ):
            with self.subTest(rule=title):
                rule = squashed(rules.split(title, 1)[1].split("\n- ", 1)[0])
                self.assertIn("? If yes,", rule)
                self.assertNotIn("(", re.sub(r"`[^`]*`", "", rule))
        for path in (self.REFERENCE, PIPELINE_METRICS):
            with self.subTest(path=path.name):
                text = path.read_text().replace("deferred_to_execution", "")
                self.assertNotRegex(text, r"(?i)\bdefer")

    def test_each_stage_gets_one_critique_and_one_rerun(self):
        loop = self.loop()
        for needle in (
            "Each stage, Seed and Execute, gets at most one Critique and one rerun.",
            "**`retry_count` is the cap, per stage.**",
            "A stage whose entry is `1` gets no second Critique and no second rerun.",
            '`{"seed": 0, "execute": 0}`',
            '`{"seed": "none", "execute": "none"}`',
            "**The first Execute after a reseed is critiqued.**",
            "run the `execute` Critique on it.",
            "**A seed rerun feeds its Execute.**",
            "A stage's decision never changes the other stage's entry.",
            "a scenario's first Seed returns `blocked` and its `seed` `retry_count` is `0`",
            "its `execute` `retry_count` is `0`, even when that Execute followed a "
            "`seed` verdict's `Seed (rerun)`",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, loop)
        self.assertNotIn("never execute-critiqued", loop)
        self.assertNotIn("`retry_count` is `0`, with `scenario_id`", loop)

    def test_reseed_follows_needs_reseed_and_a_rerun_execute_is_values_only(self):
        loop = self.loop()
        self.assertIn(
            "**Reseed on `needs_reseed: true`**, not on `mutates` alone", loop
        )
        self.assertIn("`seed_mismatch`", loop)
        self.assertIn(
            "and for a `patch_plan` whose `revised_scenario` changes `data` or "
            "`setting_overrides`, whose scenario or patch is `mutates: true`, whose "
            "category is `seed_mismatch`, or whose `check_verdicts` reseed a check.",
            loop,
        )
        self.assertIn(
            "A seed-mode verdict always runs `Seed (rerun)`, whatever `needs_reseed` says",
            loop,
        )
        self.assertIn("**A rerun carries one input, `critique_verdict_uri`**", loop)
        self.assertIn("Pass nothing else for a rerun.", loop)
        self.assertIn("starts at attempt 1 with its internal retry", loop)
        self.assertIn("first attempt from the verdict's `prior_last_attempt`", loop)
        self.assertIn(
            "`<scenario_id>_seeded_scenario_critique_reseed_<mode>.json`, named by "
            "the verdict's `mode`",
            loop,
        )
        self.assertIn("**Seeded file without a reseed.**", loop)
        self.assertNotIn("_seeded_scenario_critique_reseed.json", loop)
        for gone in (
            "start_attempt",
            "allow_internal_retry",
            "output_suffix",
            "seeded_override_uri",
            "scenario_override_uri",
            ".rerun.json",
        ):
            self.assertNotIn(gone, loop)

    def test_each_verdict_runs_the_stages_its_reference_names(self):
        loop = self.loop()
        for needle in (
            "A `seed` verdict (`reseed` or `patch_plan`) runs `Seed (rerun)`, then, when it passes, the scenario's first Execute, both with that verdict's URI.",
            "An `execute` verdict with `needs_reseed: true` runs `Seed (rerun)`, then `Execute (rerun)`, both with that verdict's URI.",
            "An `execute` verdict with `needs_reseed: false` runs `Execute (rerun)` only.",
        ):
            self.assertIn(needle, loop)

    def test_state_is_recorded_only_for_steps_that_happened(self):
        loop = self.loop()
        self.assertIn("**Record only what has happened.**", loop)
        self.assertIn("only when `Execute (rerun)` returns a valid result", loop)
        self.assertIn(
            "`retried` is `true` exactly when a rerun produced the final result", loop
        )
        self.assertIn(
            "A step that fails, is skipped, or returns no valid result leaves them alone",
            loop,
        )

    def test_the_decision_passed_to_report_is_the_one_applied(self):
        loop = self.loop()
        self.assertIn(
            "`final_critique_decision` is the decision actually applied", loop
        )
        for row in self.outcome_rows("### Seed Critique") + self.outcome_rows(
            "### Execute Critique"
        ):
            with self.subTest(outcome=row[0]):
                self.assertEqual(4, len(row))
                outcome, retry, decision, receives = row
                self.assertIn(retry, ("`0`", "`1`"))
                self.assertTrue(all(cell for cell in row))
                if "failed open" in outcome:
                    self.assertEqual("`accept`", decision)
                    self.assertEqual("`0`", retry)
                if "Seed (rerun)` passed" in outcome and "Execute" not in outcome:
                    self.assertIn("`retried` is `true`", receives)
                if "but its Execute was skipped" in outcome:
                    self.assertIn("`execute_attempt_prefix` `none`", receives)
                    self.assertIn("`retried` is `true`", receives)
                if "with no reseed file" in outcome:
                    self.assertEqual("`accept`", decision)
                    self.assertIn("the original blocked Seed result", receives)
                    self.assertIn("`retried` is `false`", receives)
                if "launched but errored" in outcome:
                    self.assertEqual("`accept`", decision)
                    self.assertIn("`retried` stays", receives)
                if "its Execute returned `failed`" in outcome:
                    self.assertIn("Execute Critique table", receives)
                    self.assertIn("`retried` is `true`", receives)

    def test_every_decision_has_an_outcome_row_for_each_critique_path(self):
        seed = " ".join(r[0] for r in self.outcome_rows("### Seed Critique")).replace(
            "`", ""
        )
        execute = " ".join(
            r[0] for r in self.outcome_rows("### Execute Critique")
        ).replace("`", "")
        for needle in (
            "accept",
            "reseed",
            "failed or blocked and uploaded its reseed file",
            "timed out or returned no result, with no reseed file",
        ):
            self.assertIn(needle, seed)
        for needle in (
            "relabel",
            "reseed",
            "failed, blocked, timed out",
            "launched but errored, timed out, or returned no valid result",
        ):
            self.assertIn(needle, execute)

    def test_a_patch_comes_from_the_critique_verdict(self):
        loop = self.loop()
        self.assertIn(
            "the plan verdict's `revised_plan` through `write_test_plan.py`", loop
        )
        self.assertIn("(`revised_scenario`, else the plan entry)", loop)
        for gone in ("patch_uri", "plan_v2"):
            self.assertNotIn(gone, loop)
        report = squashed(self.REPORT.read_text())
        self.assertIn(
            "Never edit either file or apply a Critique decision yourself", report
        )

    def test_report_uses_only_what_the_orchestrator_passes(self):
        loop = self.loop()
        self.assertIn(
            "Always pass every scenario's final `execute_attempt_prefix` (or `none`), `critique_uris`, `final_critique_decision`, and `retried`",
            loop,
        )
        self.assertIn("from the `resolved.json` of the run behind that prefix", loop)
        self.assertIn("no Critique fields at all", loop)
        report = squashed(self.REPORT.read_text())
        self.assertIn("scripts/merge_test_run.py", report)
        self.assertIn("coordination file's `scenarios.<scenario_id>` entry", report)
        script = squashed(MERGE_SCRIPT.read_text())
        for field in (
            "execute_attempt_prefix",
            "critique_uris",
            "final_critique_decision",
            "retried",
            "execute_return",
        ):
            with self.subTest(field=field):
                self.assertIn(f'"{field}"', script)
        for gone in (
            "Load only the `execute_attempt_prefix`",
            "Download the `resolved.json`",
            "Write `critique_decisions`",
        ):
            self.assertNotIn(gone, report)
        for gone in (
            "active_seeded_override_uri",
            "active_scenario_override_uri",
            ".rerun.json",
            "rerun_stages",
            "`critique_decision`",
            "`retried` tag",
        ):
            self.assertNotIn(gone, report)

    def test_requests_are_values_only_and_metrics_are_named(self):
        loop = self.stage()
        self.assertIn("carries only values", loop)
        self.assertIn("never free-form prose", loop)
        self.assertIn("carries only `critique_verdict_uri`", loop)
        for slug in ("critique", "seed_rerun", "execute_rerun"):
            self.assertIn(f"`{slug}`", loop)
        for key in ("retry_count", "final_critique_decision", "retried"):
            self.assertIn(key, self.loop())
        for gone in ("active_scenario_override_uri", "active_seeded_override_uri"):
            self.assertNotIn(gone, self.loop())

    def test_platform_files_name_the_critique_agent_after_seed(self):
        for path in PLATFORMS:
            with self.subTest(platform=path.name):
                values = values_table(sections(path.read_text())["Values"])
                self.assertEqual(
                    "Agentic Testing Critique Agent", values["Critique agent"]
                )
                keys = list(values)
                self.assertEqual(
                    keys.index("Seed agent") + 1, keys.index("Critique agent")
                )


class LocaleTests(unittest.TestCase):
    def test_native_platforms_run_in_the_default_language_and_block_a_locale(self):
        for path in COMPLETE_PLATFORMS:
            with self.subTest(platform=path.name):
                rows = values_table(sections(path.read_text())["Plan"])
                self.assertTrue(rows["Locales"].startswith("None."))
        execute = re.sub(
            r"\s+",
            " ",
            (
                ROOT / "skills" / "agentic-testing-execute-mobile" / "SKILL.md"
            ).read_text(),
        )
        self.assertNotIn("`locale`: the drivers cannot", execute)
        self.assertIn(
            "The mobile drivers cannot switch the app's language",
            (ROOT / "scripts" / "resolve_scenario.py").read_text(),
        )

    def test_web_names_its_locales_and_plan_falls_back_to_the_default(self):
        rows = values_table(sections(WEB_PLATFORM.read_text())["Plan"])
        self.assertFalse(rows["Locales"].startswith("None"))
        plan = re.sub(r"\s+", " ", PLAN_PR_REFERENCE.read_text())
        self.assertIn("runs in the app's default language", plan)

    def test_plan_returns_pr_context_as_pr_context_uri_not_plan_uri(self):
        upload = sections(PLAN_PR_REFERENCE.read_text())["Upload"]
        self.assertIn("as `pr_context_uri`", upload)
        self.assertIn("Do not set `plan_uri`", upload)


class ResearchGroundingTests(unittest.TestCase):
    CODE_SEARCH_WEB = PR_ANALYSIS_SKILL.parent / "code-search-web.md"
    WEB_POLICY = PLAN_SKILL.parent / "references" / "web" / "policy.md"
    EXECUTE_WEB = ROOT / "skills" / "agentic-testing-execute-web" / "SKILL.md"
    OVERRIDES = ROOT / "references" / "browser-country-override.md"

    def test_research_follows_each_outcome_and_its_input(self):
        research = squashed(PR_ANALYSIS_SKILL.read_text())
        for needle in (
            "Follow each tap through every handler, screen, and modal, changed or not, and cite where it ends in `evidence`.",
            "Trace the changed branch's input through every filter and allowlist.",
            "If you cannot show both, write no entry; add a `blocked_notes` line.",
        ):
            self.assertIn(needle, research)

    def test_each_stage_holds_its_own_country_and_language_rules(self):
        expected = {
            self.CODE_SEARCH_WEB: (
                "**Countries.** A `country`, such as `MEX`, is the market a retailer, brand, or visitor is in. It never sets the language, and a signed-in user's country comes from the account.",
                "For each country-specific rule, eligibility, or availability the change touches, record in `evidence` the `file:line` that reads the country.",
                "**Languages.** A `locale`, such as `de_DE`, picks the translations in `lang/<locale>.json`. It never sets the country.",
                "For each locale in `locales`, record in `evidence` its language override",
                "a control string",
            ),
            self.WEB_POLICY: (
                "Add a `country` scenario only for a country difference Research recorded",
                "Leave `locale` out unless the change also needs that language.",
                "A signed-in scenario's `data` asks for an account in that country.",
                "Say in `plan_summary` which country and why.",
                "Add a `locale` scenario only for a translation, localization, or language-dependent UI change Research recorded",
                "Leave `country` out unless the change also needs that country.",
                "Say in `plan_summary` which language and why.",
                "Never give it a `blocked_reason` because the run may lack translations.",
            ),
            self.EXECUTE_WEB: (
                "apply the language override `entry_state` names",
                "never from the locale code",
                "keep the path, query, and hash",
                "never rewrite external links, language-switch links, or the app's own links and redirects",
                "document.documentElement.lang",
                "English is a translation `fail` only on a confirmed page",
            ),
        }
        for path, needles in expected.items():
            text = squashed(path.read_text())
            for needle in needles:
                with self.subTest(doc=path.name, needle=needle):
                    self.assertIn(needle, text)
        self.assertNotIn("missing localization build", self.WEB_POLICY.read_text())
        self.assertNotIn("missing localization build", self.EXECUTE_WEB.read_text())
        resolver = (ROOT / "scripts" / "resolve_scenario.py").read_text()
        self.assertIn('WEB_PR_LOCALES = ("en", "en_US")', resolver)
        self.assertIn('"missing localization build"', resolver)
        self.assertIn('["yarn", "dev"', (ROOT / "scripts" / "setup_web.py").read_text())

    def test_web_build_is_the_same_for_pr_and_feature_runs(self):
        setup = (ROOT / "scripts" / "setup_web.py").read_text()
        self.assertNotIn("run_type", setup)
        self.assertNotIn("run_type", (ROOT / "scripts" / "build_web.py").read_text())
        self.assertIn('["yarn", "dev"', setup)

    def test_country_and_language_are_separate_scenario_fields(self):
        handoff = HANDOFF.read_text()
        for needle in (
            '"locale": "<optional: the language to run in, such as de_DE or pl_PL>"',
            '"country": "<optional, web only: the ISO 3166-1 alpha-3 country to run in, such as MEX>"',
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, handoff)
        execute = squashed(self.EXECUTE_WEB.read_text())
        for needle in (
            "If the scenario has a `country`, set it as `<AT>/references/browser-country-override.md` says, before opening the entry route.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, execute)
        self.assertNotIn("locale override", self.OVERRIDES.read_text())

    def test_unsuccessful_completions_carry_a_bounded_reason(self):
        verdicts = squashed(VERDICTS.read_text())
        self.assertIn(
            "when it is `failed`, `blocked`, `timed_out`, or `inconclusive`, `--reason` "
            "with its `failure_classifications` key and `--message` with the row's "
            "`message`",
            verdicts,
        )
        self.assertIn("`missing_localization` for that block", verdicts)
        self.assertIn("only `blocked` chooses", verdicts)
        metrics = squashed(sections(PIPELINE_METRICS.read_text())["Outcomes"])
        self.assertIn("`--reason` and `blocked_by` are metric tags", metrics)
        self.assertIn(
            "`--message` is high cardinality, so it is a log attribute only", metrics
        )

    def test_each_critique_skill_note_is_one_log_attribute(self):
        metrics = squashed(PIPELINE_METRICS.read_text())
        script = squashed((ROOT / "scripts" / "check_critique_verdict.py").read_text())
        self.assertIn(
            'one log `--attribute skill_note_<n>="<target_skill> · <rule>: '
            '<suggestion>"` per `suggested_skill_fix` note, `<n>` counting from 1.',
            script,
        )
        self.assertNotIn("skill_note_", metrics)
        self.assertNotIn("`target_skill` as log", metrics)

    def test_no_shared_reference_holds_the_locale_rules(self):
        for path in (
            ROOT / "references" / "multi-locale-tests.md",
            self.EXECUTE_WEB.parent / "references" / "navigation.md",
        ):
            with self.subTest(doc=path.name):
                self.assertFalse(path.exists())
        for needle in (
            "control string",
            "language switch",
            "`yarn dev`",
            "getLocalePrefix",
        ):
            for path in (PR_ANALYSIS_SKILL, PLAN_SKILL, self.OVERRIDES):
                with self.subTest(needle=needle, doc=path.name):
                    self.assertNotIn(needle, path.read_text())

    def test_no_doc_promises_a_locale_url_prefix(self):
        for path in (
            self.EXECUTE_WEB,
            self.OVERRIDES,
            WEB_PLATFORM,
            self.CODE_SEARCH_WEB,
            self.WEB_POLICY,
            PLAN_SKILL,
            PR_ANALYSIS_SKILL,
        ):
            with self.subTest(doc=path.name):
                self.assertNotRegex(path.read_text(), r"(?i)/de(-de)?/")


class ViewportTests(unittest.TestCase):
    DRIVERS = ROOT / "skills" / "agentic-testing-execute-mobile" / "drivers"
    EXECUTE = ROOT / "skills" / "agentic-testing-execute-mobile" / "SKILL.md"
    GUIDES = ROOT / "skills" / "agentic-testing-research" / "references"
    SUPPORTED = {"android": "`mobile` only", "ios": "`mobile`, an iPhone"}

    def test_execute_blocks_a_viewport_its_driver_does_not_support(self):
        text = squashed(self.EXECUTE.read_text())
        self.assertIn(
            "a scenario's `viewport`, when set, is one the driver's Gate", text
        )
        self.assertIn("names `viewport_dimensions` only when the driver supports", text)

    def test_every_driver_lists_its_viewports_and_blocks_the_rest(self):
        for name, supported in self.SUPPORTED.items():
            with self.subTest(platform=name):
                gate = squashed(
                    sections((self.DRIVERS / f"{name}.md").read_text())["Gate"]
                )
                self.assertIn(f"Supported viewports: {supported}", gate)
                self.assertIn("is `blocked` with a reason that names `viewport`", gate)
                self.assertIn("names `viewport_dimensions`", gate)

    def test_ios_boots_an_ipad_for_a_tablet_and_reports_the_model(self):
        driver = sections((self.DRIVERS / "ios.md").read_text())
        gate = squashed(driver["Gate"])
        self.assertIn("`tablet`, an iPad", gate)
        prepare = driver["Prepare"]
        for needed in (
            "DEFAULT_SIM_IPAD_DEVICE",
            "DEFAULT_SIM_DEVICE",
            "supportedDeviceTypes",
            "/tmp/agentic-testing.udid",
            "add-root-cert",
            'echo "model=$DEVICE',
        ):
            self.assertIn(needed, prepare)
        device = squashed(driver["Device"])
        self.assertIn("`model`", device)
        self.assertIn("`viewport` (`mobile` or `tablet`)", device)

    def test_the_ios_guide_names_both_viewports_and_no_dimensions(self):
        screens = squashed(
            sections((self.GUIDES / "code-search-ios.md").read_text())[
                "Screens and view state"
            ]
        )
        self.assertIn("`mobile` (iPhone) and `tablet` (iPad)", screens)
        self.assertIn("horizontalSizeClass", screens)
        self.assertIn("`viewports: []`", screens)
        self.assertIn("Leave `dimensions` `null`", screens)


class EntryLinkTests(unittest.TestCase):
    DRIVERS = ROOT / "skills" / "agentic-testing-execute-mobile" / "drivers"
    EXECUTE = ROOT / "skills" / "agentic-testing-execute-mobile" / "SKILL.md"
    GUIDES = ROOT / "skills" / "agentic-testing-research" / "references"

    def test_native_platforms_open_links_on_retailer_only(self):
        for path in COMPLETE_PLATFORMS:
            with self.subTest(platform=path.name):
                route = values_table(sections(path.read_text())["Plan"])["Entry route"]
                self.assertTrue(route.startswith("Link only:"), route)
                self.assertIn("`retailer` only", route)
                self.assertIn("Links section", route)

    def test_web_entry_route_stays_a_page_path(self):
        route = values_table(sections(WEB_PLATFORM.read_text())["Plan"])["Entry route"]
        self.assertFalse(route.startswith("Link only"))

    def test_every_native_guide_says_how_to_find_a_live_link_handler(self):
        for name in ("android", "ios"):
            with self.subTest(platform=name):
                links = sections((self.GUIDES / f"code-search-{name}.md").read_text())[
                    "Links"
                ]
                self.assertIn("DeepLinkHandler", links)
                self.assertIn("`brand` surface never gets an `entry_route`", links)

    def test_every_driver_opens_links_on_retailer_only(self):
        for name in ("android", "ios"):
            with self.subTest(platform=name):
                driver = sections((self.DRIVERS / f"{name}.md").read_text())
                self.assertIn("Open link", driver)
                self.assertIn("**Open link** supports `retailer` only", driver["Gate"])
                self.assertIn("<entry_route>", driver["Open link"])
                self.assertIn("`blocked`", driver["Open link"])
                self.assertIn("- pressKey: Home", driver["Open link"])
                self.assertIn("- openLink:", driver["Open link"])
        android = sections((self.DRIVERS / "android.md").read_text())["Open link"]
        self.assertIn("pm set-app-links-user-selection", android)
        self.assertIn(
            "say in the landing check's `evidence` that the fallback ran",
            re.sub(r"\s+", " ", android),
        )

    def test_execute_opens_the_link_in_the_running_app_after_the_entry_state(self):
        text = re.sub(r"\s+", " ", self.EXECUTE.read_text())
        self.assertIn("**Sign in**, **Open link**", text)
        self.assertIn("an app the driver's **Open link** supports", text)
        self.assertIn("sends the signed-in app to the background", text)
        self.assertIn("Never kill or relaunch the app to open it", text)

    def test_shared_stages_treat_a_link_only_route_as_under_test(self):
        for path in (PLAN_SKILL, PR_ANALYSIS_SKILL, HANDOFF, VERDICTS):
            with self.subTest(doc=path.name):
                self.assertRegex(
                    re.sub(r"\s+", " ", path.read_text()), r"(?i)link[- ]only"
                )
        skill = re.sub(r"\s+", " ", PLAN_SKILL.read_text())
        self.assertIn(
            "follow [references/link-entry.md](references/link-entry.md)", skill
        )
        self.assertNotIn("The first check says where the link lands", skill)
        plan = (
            skill
            + " "
            + re.sub(r"\s+", " ", LINK_ENTRY.read_text())
            + " "
            + re.sub(r"\s+", " ", PLAN_PR_REFERENCE.read_text())
        )
        self.assertIn("The first check says where the link lands", plan)
        self.assertIn("so every landing check can fail", plan)
        self.assertIn("earns one scenario for that branch per surface", plan)
        self.assertIn("on any one audience from `link_audiences`", plan)
        self.assertIn(
            "ties the scenario to that change in `coverage` (see "
            '"Account for every changed outcome" in `references/pr.md`)',
            plan,
        )
        self.assertIn("Writing the plan's step 1 sends you here", plan)
        self.assertIn("The steps begin on the screen the link opened", plan)
        self.assertIn("checks where the link lands has `steps: []`", plan)
        self.assertIn("Signed in, unless the screen works logged out", plan)
        self.assertNotIn("logged out, on the login screen", plan)
        self.assertIn(
            "except the setting-off link scenario in `references/link-entry.md`", plan
        )
        research = re.sub(r"\s+", " ", PR_ANALYSIS_SKILL.read_text())
        self.assertIn(
            "Leave out screens that only audiences outside `link_audiences` reach",
            research,
        )
        self.assertIn("each state is an audience of it", research)
        self.assertIn("A change only to the screen it opens does not count", research)
        self.assertIn("start it with the audiences it is for", research)
        self.assertNotIn("deep links are not supported", plan)
        for field in ("link_audiences", "link_destinations"):
            with self.subTest(field=field):
                self.assertIn(f"`{field}`", plan)
                self.assertIn(f"`{field}`", PR_ANALYSIS_SKILL.read_text())
        self.assertNotIn(
            "as a `workflow_alteration` entry, so the plan",
            re.sub(r"\s+", " ", PR_ANALYSIS_SKILL.read_text()),
        )
        verdicts = re.sub(r"\s+", " ", VERDICTS.read_text())
        self.assertIn(
            "A link that a link-only `entry_route` opens is under test", verdicts
        )


class WebPlatformFileTests(unittest.TestCase):
    def test_web_names_no_other_platform(self):
        self.assertNotRegex(WEB_PLATFORM.read_text(), r"(?i)\b(android|ios)\b")

    def test_web_has_the_sections_and_values_the_stages_on_it_need(self):
        found = sections(WEB_PLATFORM.read_text())
        self.assertEqual(list(WEB_SECTIONS), list(found))
        for name in WEB_SECTIONS:
            self.assertTrue(found[name], f"{name} is empty")
        rows = values_table(found["Values"])
        self.assertEqual(sorted(WEB_VALUES), sorted(rows))
        self.assertEqual("Faire/frontend", rows["Repository"])
        self.assertIn("<workspace_root>/frontend", rows["Checkout"])
        self.assertEqual(
            "s3://faire-us-east-1-tools2-e2e-data/test-artifacts/frontend/<run_id>",
            rows["S3 run prefix"],
        )
        self.assertEqual(
            "shared-eng/agentic-testing/skills/agentic-testing-report/SKILL.md",
            rows["Report skill"],
        )
        self.assertTrue(
            (ROOT.parent / rows["Execute skill"].removeprefix("shared-eng/")).is_file()
        )

    def test_web_plans_and_seeds_through_the_shared_skills(self):
        found = sections(WEB_PLATFORM.read_text())
        values = values_table(found["Values"])
        self.assertEqual(
            "shared-eng/agentic-testing/skills/agentic-testing-test-case-generator/SKILL.md",
            values["Plan skill"],
        )
        self.assertEqual("web", values["Client"])
        self.assertTrue(
            (ROOT.parent / values["Seed skill"].removeprefix("shared-eng/")).is_file()
        )
        self.assertEqual("new_staging", values["Seed environment"])
        rows = values_table(found["Plan"])
        self.assertEqual(sorted(PLAN_VALUES + WEB_PLAN_VALUES), sorted(rows))
        self.assertEqual(
            "shared-eng/agentic-testing/skills/agentic-testing-research/SKILL.md",
            values["Research skill"],
        )
        for path in (rows["Code search guide"], values["Research skill"]):
            self.assertTrue((ROOT.parent / path.removeprefix("shared-eng/")).is_file())
        self.assertTrue(rows["Code search guide"].endswith("/code-search-web.md"))
        for field in ("PR context command", "Plan folder command"):
            self.assertIn("scripts/pr_context.py", rows[field])
        self.assertTrue((ROOT / "scripts" / "pr_context.py").is_file())

    def test_web_names_its_agents_and_keeps_the_stage_skill_fallbacks(self):
        values = values_table(sections(WEB_PLATFORM.read_text())["Values"])
        for field, agent in WEB_AGENTS.items():
            with self.subTest(field=field):
                self.assertEqual(agent, values[field])
        android = values_table(
            sections((ROOT / "platforms" / "android.md").read_text())["Values"]
        )
        for field in ("Research agent", "Seed agent"):
            with self.subTest(field=field):
                self.assertEqual(android[field], values[field])
        for field in ("Seed skill", "Execute skill"):
            with self.subTest(field=field):
                path_in_repo = values[field].removeprefix("shared-eng/")
                self.assertTrue((ROOT.parent / path_in_repo).is_file(), field)

    def test_web_runs_one_build_for_every_app(self):
        build = re.sub(r"\s+", " ", sections(WEB_PLATFORM.read_text())["Build"])
        self.assertIn("one Build", build)
        self.assertIn("no `app`", build)

    def test_web_build_skill_exists_and_runs_the_script(self):
        skill = ROOT / "skills" / "agentic-testing-build-web" / "SKILL.md"
        text = skill.read_text()
        self.assertIn("name: agentic-testing-build-web", text)
        self.assertIn("scripts/build_web.py", text)
        self.assertIn("setup_run.py fetch", text)
        self.assertIn("run.json", text)
        self.assertIn("workspace_root", text)
        self.assertTrue((ROOT / "scripts" / "build_web.py").is_file())
        self.assertIn(
            "skills/agentic-testing-build-web/SKILL.md", WEB_PLATFORM.read_text()
        )

    def test_no_doc_calls_setup_run_root(self):
        for path in sorted((ROOT / "skills").rglob("*.md")) + [WEB_PLATFORM]:
            with self.subTest(doc=str(path.relative_to(ROOT))):
                self.assertNotIn("setup_run.py root", path.read_text())

    def test_web_execute_skill_runs_one_scenario_through_the_shared_contract(self):
        skill = ROOT / "skills" / "agentic-testing-execute-web"
        text = (skill / "SKILL.md").read_text()
        self.assertIn("name: agentic-testing-execute-web", text)
        for needle in (
            "handoff.md",
            "verdict-semantics.md",
            "test_plan.json",
            "resolve_scenario.py",
            "attempt-<n>",
            "references/driver.md",
        ):
            self.assertIn(needle, text)
        driver = (skill / "references" / "driver.md").read_text()
        self.assertIn("setup_web.py", driver)
        self.assertTrue((ROOT / "scripts" / "setup_web.py").is_file())
        execute = re.sub(
            r"\s+", " ", sections(WEB_PLATFORM.read_text())["Execute inputs"]
        )
        self.assertIn("setup_web.py", execute)
        for doc in (text, driver, execute):
            self.assertNotRegex(doc, r"(?i)cursor|warp")

    def test_web_execute_sets_the_test_token_before_the_app_loads(self):
        skill = ROOT / "skills" / "agentic-testing-execute-web"
        driver = (skill / "references" / "driver.md").read_text()
        prepare = sections(driver)["Prepare"]
        self.assertLess(
            prepare.index("**Set the test token**"),
            prepare.index("agent-browser reload"),
        )
        self.assertLess(
            prepare.index("agent-browser reload"),
            prepare.index("**Prove the test token**"),
        )
        token = sections(driver)["Set the test token"]
        self.assertIn(
            "localStorage.setItem('E2E_TEST_TOKEN', 'agentic-<scenario_id>')", token
        )
        self.assertIn("localStorage.getItem('E2E_TEST_TOKEN')", token)
        self.assertIn("reason `startup`", token)
        text = (skill / "SKILL.md").read_text()
        step2 = next(
            line for line in text.splitlines() if line.startswith("Run **Prepare**")
        )
        self.assertIn("**Prove the test token**", step2)
        ready = next(
            line for line in text.splitlines() if "**Ready to test first.**" in line
        )
        self.assertIn("**Prove the test token**", ready)


class PlanSkillTests(unittest.TestCase):
    SKILLS = (PLAN_SKILL, PLAN_PR_REFERENCE, LINK_ENTRY, PR_ANALYSIS_SKILL)

    @staticmethod
    def plan_parts():
        stage, writing = PLAN_SKILL.read_text().split("\n## Writing the plan\n")
        writing, rest = writing.split("\n## Return\n")
        return stage + rest, writing

    def test_plan_skills_name_no_platform(self):
        for skill in self.SKILLS:
            with self.subTest(skill=skill.parent.name):
                self.assertNotRegex(
                    skill.read_text(), r"(?i)\b(android|ios|kotlin|swift)\b"
                )

    def test_plan_skill_names_only_platform_fields_that_exist(self):
        known = (
            set(SECTIONS)
            | set(VALUES)
            | set(PLAN_VALUES)
            | set(MOBILE_PLAN_VALUES)
            | set(WEB_PLAN_VALUES)
        )
        text = re.sub(r"\s+", " ", self.plan_parts()[0])
        named = set(re.findall(r"\*\*([A-Z][^*]+)\*\*", text))
        self.assertTrue(named, "the Plan skill names no platform fields")
        self.assertLessEqual(named, known, f"unknown fields: {sorted(named - known)}")

    def test_pr_analysis_skill_names_the_plan_values_it_uses(self):
        text = re.sub(r"\s+", " ", PR_ANALYSIS_SKILL.read_text())
        for field in ("Code search guide", "Plan folder command", "Checkout"):
            self.assertIn(f"**{field}**", text)

    def test_plan_skill_names_the_shared_pr_analysis_skill(self):
        self.assertIn(
            "shared-eng/agentic-testing/skills/agentic-testing-research/references/pr.md",
            re.sub(r"\s+", " ", PLAN_PR_REFERENCE.read_text()),
        )

    def test_no_platform_promises_actions_inside_a_sub_second_window(self):
        for path in PLATFORMS:
            with self.subTest(platform=path.name):
                timing = values_table(sections(path.read_text())["Plan"])["Timing"]
                self.assertNotIn("milliseconds", timing)
                self.assertRegex(timing, r"not (controlled|measured)")
                self.assertTrue(
                    timing.startswith(
                        "Not established." if path == WEB_PLATFORM else "Seconds."
                    ),
                    timing,
                )

    def test_expected_results_are_verified_and_unsettled_ones_blocked(self):
        research = re.sub(r"\s+", " ", PR_ANALYSIS_SKILL.read_text())
        self.assertIn("Verify each outcome; never guess it.", research)
        self.assertNotIn("by symmetry", research)
        self.assertIn("A feature doc in `docs` outranks the code", research)
        self.assertNotIn("never outrank the code", research)
        self.assertIn("add a `blocked_notes` line asking", research)
        self.assertIn(
            "Focus on whether the changed feature works and looks right", research
        )
        self.assertIn(
            "through the described actions, not only that the screen could show it",
            research,
        )
        stage, writing = self.plan_parts()
        stage = re.sub(r"\s+", " ", stage)
        writing = re.sub(r"\s+", " ", writing)
        self.assertIn("expected result has a basis (Writing checks)", stage)
        self.assertNotIn("never re-verify them", writing)
        self.assertIn("which outranks the code", writing)
        self.assertIn("move the check to a blocked scenario", writing)

    def test_plan_names_the_exact_screen_and_what_each_branch_shows(self):
        writing = squashed(self.plan_parts()[1])
        section = writing.split("### Exact screen and expected result", 1)[1]
        section = section.split("### Procedure", 1)[0]
        for needle in (
            "Execute reads no code",
            "exact page or screen and mode",
            "If another shares its title, `entry_state` names what tells this one apart",
            "`data` asks for that state",
            "For control and variant",
            "never guessed from the setting name or another screen",
            "If nothing differs, check what holds in both.",
        ):
            self.assertIn(needle, section)

    def test_a_scenario_is_run_or_blocked_with_no_deferred_state(self):
        for path in (
            PLAN_SKILL,
            LINK_ENTRY,
            HANDOFF,
            PR_ANALYSIS_SKILL,
            PIPELINE_SKILL,
        ):
            with self.subTest(doc=path.name):
                text = path.read_text()
                self.assertNotRegex(text, r"(?i)\bdefer(?!red_to_execution)")
        self.assertIn(
            "**A scenario is run or blocked.**", squashed(PLAN_SKILL.read_text())
        )
        pipeline = squashed(PIPELINE_SKILL.read_text())
        self.assertIn("`data` and no `blocked_reason`. Supply each Seed", pipeline)
        self.assertIn(
            "Launch one subagent per scenario without `blocked_reason`", pipeline
        )
        self.assertIn(
            "A scenario with `blocked_reason` is done when Plan passes: it gets no Seed or Execute",
            pipeline,
        )
        self.assertIn(
            "A scenario the plan blocked is `blocked` with its `blocked_reason` as "
            "`message`, `scenario` and `unreachable`, and every row `blocked`",
            squashed(MERGE_SCRIPT.read_text()),
        )

    def test_report_merges_through_the_script_only(self):
        report = squashed(
            (ROOT / "skills" / "agentic-testing-report" / "SKILL.md").read_text()
        )
        self.assertIn("### Step 1 — Collect and merge", report)
        self.assertIn("re-run the script instead", report)
        self.assertIn("`tests/test_merge_test_run.py` hold every merge rule", report)
        for gone in (
            "plan_v2",
            ".rerun.json",
            "add a blank line",
            "Read the critique files named in the passed `critique_uris`",
            "failure_totals",
        ):
            self.assertNotIn(gone, report)
        script = squashed(MERGE_SCRIPT.read_text())
        self.assertIn(
            "`— Critique: <rationale>` appended for the seed, then the execute", script
        )
        self.assertIn("on an empty string it is just `Critique: <rationale>`", script)

    def test_report_shows_critique_frames_with_no_label(self):
        script = MERGE_SCRIPT.read_text()
        self.assertIn(
            'f"{resources}/critique/{sid}/", plan_dir / "critique" / sid', script
        )
        report = (ROOT / "skills" / "agentic-testing-report" / "SKILL.md").read_text()
        renderer = (ROOT / "scripts" / "render_report.py").read_text()
        for text in (report, renderer):
            self.assertNotIn("Proven by Critique frame", text)
        self.assertNotIn("test_plan.seeded.json", renderer.split('"""', 2)[1])

    def test_writing_the_plan_names_the_plan_values_it_uses(self):
        text = re.sub(r"\s+", " ", self.plan_parts()[1])
        for field in (
            "Plan file",
            "Apps",
            "Entry route",
        ):
            self.assertIn(f"**{field}**", text)

    def test_pr_reference_names_the_plan_folder_command(self):
        text = re.sub(r"\s+", " ", PLAN_PR_REFERENCE.read_text())
        self.assertIn("**Plan folder command**", text)
        self.assertIn("**Theme**", text)
        self.assertIn("**Locales**", text)
        self.assertIn("**Timing**", text)

    def test_plan_works_from_the_checkout_at_source_sha(self):
        text = re.sub(r"\s+", " ", PLAN_SKILL.read_text())
        self.assertIn("follow handoff.md's Checkout in **Checkout**", text)
        self.assertIn("a failed checkout or download is `blocked`", text)
        self.assertIn("Work from its **Checkout**", text)
        self.assertIn(
            "Before returning, repeat handoff.md's Checkout so Report starts at `source_sha`",
            text,
        )
        self.assertNotIn("Plan never opens the source", text)
        self.assertNotIn("Plan needs no checkout", text)

    def test_pr_review_keeps_the_diff_review(self):
        text = re.sub(r"\s+", " ", PLAN_PR_REFERENCE.read_text())
        review = text.split("## Review additions", 1)[1].split("## Upload", 1)[0]
        self.assertIn("against `git diff` from the merge base to `source_sha`", review)
        self.assertIn("changed-path coverage", review)
        self.assertIn("control and setting coverage", review)

    def test_required_apps_are_mapped_from_the_code(self):
        text = re.sub(r"\s+", " ", PLAN_SKILL.read_text())
        step = text.split("#### 5. Name the apps each scenario needs", 1)[1]
        step = step.split("### Output", 1)[0]
        self.assertIn("the app whose `routeMatcher` claims the path", step)
        self.assertIn("packages/*/*/hive.config.ts", step)
        self.assertIn("any sign-in or sign-up page", step)
        self.assertIn("a head start and a cross-check, never a replacement", step)


class DeviceCapabilityTests(unittest.TestCase):
    """What Execute can do to a mobile device, stated once and used everywhere."""

    DRIVERS = ROOT / "skills" / "agentic-testing-execute-mobile" / "drivers"
    EXECUTE = ROOT / "skills" / "agentic-testing-execute-mobile" / "SKILL.md"
    PLAN = ROOT / "skills" / "agentic-testing-test-case-generator" / "SKILL.md"
    STEPS = (
        "Turn the network off.",
        "Turn the network back on.",
        "fail as connection lost.",
        "fail as timed out.",
    )

    def plan_row(self, platform, field):
        text = (ROOT / "platforms" / f"{platform}.md").read_text()
        return values_table(sections(text)["Plan"])[field]

    def test_web_has_no_device_rows(self):
        rows = values_table(
            sections((ROOT / "platforms" / "web.md").read_text())["Plan"]
        )
        self.assertFalse(set(MOBILE_PLAN_VALUES) & set(rows))

    def test_network_rows_say_what_each_platform_can_do(self):
        android = self.plan_row("android", "Network")
        self.assertIn("airplane mode", android)
        self.assertIn("in both apps", android)
        self.assertIn("cannot fail one request", android)
        ios = self.plan_row("ios", "Network")
        self.assertTrue(ios.startswith("Both apps"))
        self.assertIn("connection lost or timed out", ios)
        self.assertIn("Video playback and web views", ios)

    def test_screen_size_rows_match_each_drivers_viewports(self):
        self.assertIn("Pixel 6", self.plan_row("android", "Screen size"))
        self.assertIn("No tablet", self.plan_row("android", "Screen size"))
        self.assertIn("(`mobile`)", self.plan_row("android", "Screen size"))
        ios = self.plan_row("ios", "Screen size")
        self.assertIn("an iPad (`tablet`)", ios)
        self.assertIn("`DEFAULT_SIM_IPAD_DEVICE`", ios)
        self.assertNotIn("No iPad", ios)
        driver = sections((self.DRIVERS / "ios.md").read_text())["Prepare"]
        self.assertIn("`DEFAULT_SIM_DEVICE`", squashed(driver))

    def test_plan_defers_only_what_a_row_rules_out_and_quotes_it(self):
        text = squashed(self.PLAN.read_text())
        self.assertNotIn("an injected network fault", text)
        self.assertIn(
            "a network condition or a screen the **Network** or **Screen size** row rules out",
            text,
        )
        self.assertIn("**A block for a device limit quotes its row**", text)
        self.assertIn("A limit no row states is not a reason to block", text)
        self.assertIn(
            "A platform file with no **Network** row has no network control", text
        )

    def test_plan_and_execute_share_the_network_step_wording(self):
        plan = squashed(self.PLAN.read_text())
        execute = squashed(self.EXECUTE.read_text())
        ios = (self.DRIVERS / "ios.md").read_text()
        for step in self.STEPS:
            self.assertIn(step, plan)
            self.assertIn(step, ios)
        for step in self.STEPS[:2]:
            self.assertIn(step, execute)
        self.assertIn("**Set network**", execute)
        self.assertIn("**A network step runs the driver's Set network**", execute)

    def test_every_driver_sets_the_network_or_says_it_cannot(self):
        android = sections((self.DRIVERS / "android.md").read_text())
        self.assertIn(
            "**Set network** supports `retailer` and `brand`", android["Gate"]
        )
        self.assertIn("- setAirplaneMode: enabled", android["Set network"])
        self.assertIn("airplane_mode_on", android["Set network"])
        self.assertIn("`disabled` flow", squashed(android["Clean up"]))
        launch = squashed(android["Launch"])
        self.assertIn("Start every attempt online", launch)
        self.assertIn("attempt 2 starts here without **Prepare**", launch)
        self.assertIn("its `disabled` flow", launch)
        ios = sections((self.DRIVERS / "ios.md").read_text())
        self.assertIn("**Set network** supports `retailer` and `brand`", ios["Gate"])
        self.assertIn("does not apply to it", squashed(ios["Gate"]))
        self.assertIn(
            '- openLink: "<url scheme>://e2e/network?<query>"', ios["Set network"]
        )
        for query in (
            "mode=inject&code=notConnectedToInternet&scope=all",
            "mode=online",
            "mode=inject&code=networkConnectionLost&scope=next",
        ):
            self.assertIn(query, ios["Set network"])
        self.assertIn("**Set network**", squashed(ios["Clean up"]))


class ExecuteResultAndRerunContractTests(unittest.TestCase):
    SKILLS = (
        ROOT / "skills" / "agentic-testing-execute-mobile" / "SKILL.md",
        ROOT / "skills" / "agentic-testing-execute-web" / "SKILL.md",
    )

    def test_execute_uploads_result_json_on_every_path_and_takes_rerun_inputs(self):
        for skill in self.SKILLS:
            text = squashed(skill.read_text())
            for needle in (
                "execute/<scenario_id>/attempt-<n>/result.json",
                "A Gate block or a failed **Prepare** uploads only `resolved.json` and `result.json`.",
                "Add the bracketed flag only when you were given that input.",
                '--scenario-id "<scenario_id>" \\ [--critique-verdict-uri "<critique_verdict_uri>"])"',
                "`resolved_uri` is `resolved.json`'s, or `null` when the script wrote no file.",
                "`result_uri`, and `resolved_uri`.",
                "`result_uri`",
                "resolve_scenario.py",
                "`resolved.json` is the scenario you run; run from it alone.",
                "when the script blocked or printed no file (with its `reason`, `blocked_by`, `message`; `setup`, `infra`, and the script's error when there is no file)",
                "Never read `test_plan.json`, an override, or a seeded file yourself.",
                (
                    "If you can't tell and `retry_allowed` is `true`"
                    if skill.parent.name.endswith("mobile")
                    else "If you cannot tell and `retry_allowed` is `true`"
                ),
                '## result.json `result.json` holds the full result object: `stage: "execute"`',
                "(the full result object the `result.json` section defines)",
                "## Return Return only `stage`, `status`, `scenario_id`, `last_attempt`, "
                "`result_uri`, `blocked_by`, `reason`, and `message`, with the same values as "
                "`result.json`.",
            ):
                with self.subTest(skill=skill.parent.name, needle=needle):
                    self.assertIn(needle, text)
            self.assertNotIn("anomalies", text)
            for gone in (
                "--scenario-override-uri",
                "--start-attempt",
                "--seeded-override-uri",
            ):
                self.assertNotIn(gone, text)
            self.assertNotIn("Return defines", text)
            self.assertNotIn("slim object", text)
        self.assertIn(
            "After the last attempt, return as Return says.",
            squashed(self.SKILLS[0].read_text()),
        )

    def test_handoff_lists_the_resolved_and_result_json_rows(self):
        text = squashed(HANDOFF.read_text())
        for needle in (
            "| `execute/<id>/attempt-<n>/resolved.json` | Execute | The first attempt of each run |",
            "| `execute/<id>/attempt-<n>/result.json` | Execute | The final attempt of each run; "
            "`carry_passes.py` may write it once more |",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, text)
        self.assertNotIn("One per attempt", HANDOFF.read_text())

    def test_execute_keeps_cited_tree_dumps_and_never_names_the_critique(self):
        dumps = {
            "agentic-testing-execute-mobile": "`NN_label.hierarchy.json`",
            "agentic-testing-execute-web": "`NN_label.snapshot.txt`",
        }
        for skill in self.SKILLS:
            text = squashed(skill.read_text())
            for needle in (
                dumps[skill.parent.name],
                "save that",
            ):
                with self.subTest(skill=skill.parent.name, needle=needle):
                    self.assertIn(needle, text)
            for absent in ("Critique", "Off screen is not absent"):
                with self.subTest(skill=skill.parent.name, absent=absent):
                    self.assertNotIn(absent, text)

    def test_execute_cuts_no_video_frames_and_leaves_short_states_inconclusive(self):
        for skill in self.SKILLS:
            text = squashed(skill.read_text())
            for absent in (
                "ffmpeg",
                ".frame.png",
                "Execute never judges from the video",
            ):
                with self.subTest(skill=skill.parent.name, absent=absent):
                    self.assertNotIn(absent, text)
            for needle in (
                "**Short-lived states.**",
                '`inconclusive` with "not seen in a screenshot", never `blocked` or `failed`',
                "The video is never evidence, and no verdict may rest on it.",
            ):
                with self.subTest(skill=skill.parent.name, needle=needle):
                    self.assertIn(needle, text)


class SeedSkillTests(unittest.TestCase):
    def test_seed_skill_names_no_platform(self):
        text = SEED_SKILL.read_text()
        self.assertNotIn("platforms/", text)
        self.assertNotRegex(text, r"(?i)\b(android|ios)\b")
        named = set(re.findall(r"\*\*([A-Z][^*]+)\*\*", text))
        self.assertFalse(named & (set(SECTIONS) | set(VALUES)), named)

    def test_seed_uploads_the_templates_it_ran_beside_seeded_uri(self):
        seed = squashed(SEED_SKILL.read_text())
        for needle in (
            "Upload the seeding recipe into the folder that holds `seed_input.json`'s `seeded_uri`: the `data_template.json` the seeding ran and each entity template file it names.",
            "keeping each template's path relative to `data_template.json`. Never copy the `.env`.",
            'upload-seed-recipe "$SEED_INPUT" seed_recipe',
            "`upload-seed-recipe` names the folder `<scenario_id>_seed_recipe`, or `<scenario_id>_seed_recipe_reseed_<mode>` from `critique_mode` when `critique_verdict_uri` is set, refuses a folder that already exists, and prints its `uri`",
            "`critique_verdict_uri`, the reseed signal: the supplied verdict URI, or `null` without one;",
            "`critique_mode`, the verdict's `mode`, or `null`;",
            "When `critique_verdict_uri` is set, its name is `<scenario_id>_seeded_scenario_critique_reseed_<mode>.json`, named by `critique_mode`",
            "It also names the recipe folder's URI when step 4 uploaded one.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, seed)
        for gone in (
            'upload "<run prefix>" "<scenario_id>_seed_recipe"',
            '"<scenario_id>_seed_recipe" seed_recipe',
        ):
            with self.subTest(gone=gone):
                self.assertNotIn(gone, seed)
        handoff = squashed(HANDOFF.read_text())
        for needle in (
            "- `<scenario_id>_seed_recipe/`: the recipe, uploaded by that scenario's Seed when its seeding ran a template, into the folder that holds its `seeded_uri`.",
            "It holds `data_template.json` and each entity template file it names",
            "It never holds the `.env`.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, handoff)

    def test_seed_evidence_is_a_recipe_a_later_run_can_repeat(self):
        seed = squashed(SEED_SKILL.read_text())
        for needle in (
            "Each row's `evidence`, written from what this Seed ran, in three parts:",
            "`request:` the request fields and values that met it;",
            "`template:` the entity template file's path in `<scenario_id>_seed_recipe/`, or `none`;",
            "`read-back:` the read-back call and the key values it returned, or `none`.",
            "Never put a password or a token in `evidence`; in a call, replace each token with a placeholder that names its entity.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, seed)
        handoff = squashed(HANDOFF.read_text())
        for needle in (
            '"evidence": "request: <fields and values that met it>; template: <path in the recipe, or none>; read-back: <call> returned <key values>, or none"',
            "Seed writes each requirement's `evidence` from what it ran, so a later run can repeat it:",
            "`evidence` never holds a password or a token;",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, handoff)
        self.assertNotIn("<data-requester result>", handoff)

    def test_a_reseed_recipe_has_its_own_folder(self):
        seed = squashed(SEED_SKILL.read_text())
        self.assertIn(
            "- **Reseed.** Ask: is `seed_input.json`'s `critique_verdict_uri` set? "
            "Yes: each `template:` path points into "
            "`<scenario_id>_seed_recipe_reseed_<mode>/`, with `critique_mode` as "
            "`<mode>`, never into `<scenario_id>_seed_recipe/`.",
            seed,
        )
        handoff = squashed(HANDOFF.read_text())
        for needle in (
            "- `<scenario_id>_seed_recipe_reseed_<mode>/`: the recipe a Critique "
            "reseed uploads beside the first one",
            "the second-try Seed file, written when `seed_input.json`'s "
            "`critique_verdict_uri` is set,",
            "so one scenario can hold a `seed` and an `execute` reseed file.",
            "The reseed's `template:` paths point into it. It never holds the `.env`.",
            "Seed uploads each folder with `handoff.py upload-seed-recipe`, which "
            "picks `<scenario_id>_seed_recipe_reseed_<mode>/` only when "
            "`seed_input.json`'s `critique_verdict_uri` is set, takes `<mode>` from "
            "its `critique_mode`, never from the seeded file's name, and refuses a "
            "folder that already exists, so a recipe is never overwritten.",
            "A verdict that does not reseed loads that run's `seeded_uri`.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, handoff)
        evidence = seed[
            seed.index("Each row's `evidence`") : seed.index("Its `WARNING:`")
        ]
        self.assertNotIn("(", evidence)

    def test_seed_evidence_covers_no_template_and_reused_data(self):
        seed = squashed(SEED_SKILL.read_text())
        for needle in (
            "- **Seeding with no template.** Ask: did the seeding run no template? "
            "Yes: `request:` holds the full call it ran, with each token as a "
            "placeholder that names its entity, and `template:` is `none`.",
            "- **Reused data.** Ask: was the requirement met by reusing data that "
            "already existed? Yes: `request:` names the reused entity and the state "
            "the requirement needs, and `read-back:` is the call that proved that state.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, seed)
        handoff = squashed(HANDOFF.read_text())
        for needle in (
            "When the seeding ran no template, `request:` holds the full call it ran "
            "and `template:` is `none`.",
            "When reused data met the requirement, `request:` names the reused entity "
            "and its needed state, and `read-back:` is the call that proved that state.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, handoff)
        evidence = seed[
            seed.index("Each row's `evidence`") : seed.index("Its `WARNING:`")
        ]
        self.assertNotIn("(", evidence)

    def test_a_met_requirement_with_no_read_back_is_not_satisfied(self):
        seed = squashed(SEED_SKILL.read_text())
        self.assertIn(
            "**A met requirement needs a read-back.** For each `met` requirement, ask: "
            "did a read-back call, from the skill's run or this Seed's read-only "
            "verification, return values that prove it? Yes: `satisfied`. No: "
            "`deferred_to_execution`, never `satisfied`.",
            seed,
        )
        self.assertIn(
            "A requirement is `satisfied` only when a read-back proves it; with no "
            "such read-back it is `deferred_to_execution`.",
            squashed(HANDOFF.read_text()),
        )

    def test_seed_and_handoff_say_defer_only_as_the_status(self):
        for path in (SEED_SKILL, HANDOFF):
            with self.subTest(path=path.name):
                text = path.read_text().replace("deferred_to_execution", "")
                self.assertNotRegex(text, r"(?i)\bdefer")

    def test_seed_skill_documents_rerun_inputs(self):
        text = squashed(SEED_SKILL.read_text())
        for needle in (
            "critique_verdict_uri",
            "resolve_seed.py",
            '[--critique-verdict-uri "<critique_verdict_uri>"]',
            "never read the verdict yourself",
            "_seeded_scenario_critique_reseed_<mode>.json",
            "`hint`, the verdict's `rationale`, or `null` without one or for a "
            "`transient_seed_error` verdict",
            "Upload a `blocked` seeded-scenario file to `seeded_uri`",
            'upload "${SEEDED_URI%/*}" "${SEEDED_URI##*/}" seeded_scenario.json',
            'When `seeded_uri` is `null`, upload nothing and return `status: "blocked"` with the `message` as `blocked_reason`.',
            'export RUN_ID="<supplied run_id>" SEED_INPUT=',
            "its `blocked_by` as `seeded_data_status.blocked_by`, and its `reason` as `blocked_cause`",
            'its `scenario` is just `{"id": "<scenario_id>"}`',
            "`artifacts` names `seeded_uri` whenever a file uploaded there, a `blocked` one included",
            "Seed reads nothing from `run.json` or `test_plan.json` itself.",
            "When `seed_input.json`'s `scenario` has empty `steps`",
            "the <app> app",
        ):
            self.assertIn(needle, text)
        for gone in (
            "`reasons`",
            "plan_v2",
            "scenario_override_uri",
            "output_suffix",
            "critique_uri`",
            ".rerun.json",
            "Read all paths and prefixes from `run.json`",
            'download "<plan_uri>" test_plan.json',
            "beside `test_plan.json`",
            "it reads `test_plan.json`",
        ):
            self.assertNotIn(gone, text)


class SlimExecuteReturnTests(unittest.TestCase):
    SKILLS = ROOT / "skills"

    def test_orchestrator_routes_on_the_slim_return_and_never_reads_result_json(self):
        text = squashed(
            (self.SKILLS / "agentic-testing-orchestrator" / "SKILL.md").read_text()
        )
        for needle in (
            "Execute returns only `stage`, `status`, `scenario_id`, `last_attempt`, "
            "`result_uri`, `blocked_by`, `reason`, and `message`. Route on that `status`",
            "its `execute_result_uri` is `result_uri`, and its `execute_attempt_prefix` is "
            "that URI without `result.json`",
            "never read it into this session",
            "Report reads each scenario's full Execute result from "
            "`run/<scenario_id>/result.json` in the attempt prefix it downloads.",
        ):
            with self.subTest(needle=needle):
                self.assertIn(needle, text)
        rerun = squashed(
            (
                self.SKILLS
                / "agentic-testing-orchestrator"
                / "references"
                / "critique-rerun.md"
            ).read_text()
        )
        self.assertIn("Execute returns a slim object.", rerun)
        self.assertIn(
            "replace `execute_result_uri`, `execute_attempt_prefix`, and `last_attempt` "
            "with the rerun's only when `Execute (rerun)` returns a valid result",
            rerun,
        )
        self.assertIn(
            "**Execute Critique inputs** carry no plan or seeded file of their own",
            rerun,
        )
        self.assertIn(
            "Only `sibling_seeded_uris` names other scenarios' seeded files.", rerun
        )
        self.assertIn(
            "with `scenario_id`, `research_uri`, `execute_result_uri`, "
            "`execute_attempt_prefix`, and `sibling_seeded_uris`.",
            text,
        )

    def test_report_and_metrics_read_each_result_json(self):
        script = squashed(MERGE_SCRIPT.read_text())
        self.assertIn(
            "Each scenario's Execute result is `<plan_dir>/run/<scenario_id>/result.json`",
            script,
        )
        self.assertIn("blocked with the slim Execute return's `message`", script)
        metrics = squashed(
            (
                self.SKILLS
                / "agentic-testing-orchestrator"
                / "references"
                / "metrics.md"
            ).read_text()
        )
        self.assertIn(
            "its Execute `result.json` at `$PLAN_DIR/run/<scenario_id>/result.json`",
            metrics,
        )


if __name__ == "__main__":
    unittest.main()
