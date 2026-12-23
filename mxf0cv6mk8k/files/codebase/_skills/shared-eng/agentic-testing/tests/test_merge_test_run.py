#!/usr/bin/env python3
import importlib.util
import io
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "merge_test_run.py"
SPEC = importlib.util.spec_from_file_location("merge_test_run", SCRIPT)
merge_test_run = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(merge_test_run)
CHECK_SPEC = importlib.util.spec_from_file_location(
    "check_report", SCRIPT.with_name("check_report.py")
)
check_report = importlib.util.module_from_spec(CHECK_SPEC)
CHECK_SPEC.loader.exec_module(check_report)

PREFIX = "s3://bucket/test-artifacts/frontend/run1"
RESOURCES = f"{PREFIX}/resources"
SHA = "a" * 40
CONTEXT = {
    "run_prefix": PREFIX,
    "resources_prefix": RESOURCES,
    "plan_uri": f"{PREFIX}/test_plan.json",
    "source_sha": SHA,
    "critique_apply": True,
}
SID = "orders"
ORIGINAL = f"{PREFIX}/{SID}_seeded_scenario.json"
SEED_RESEED = f"{PREFIX}/{SID}_seeded_scenario_critique_reseed_seed.json"
EXECUTE_RESEED = f"{PREFIX}/{SID}_seeded_scenario_critique_reseed_execute.json"
SEED_VERDICT = f"{RESOURCES}/critique/{SID}_seed_critique_verdict.json"
EXECUTE_VERDICT = f"{RESOURCES}/critique/{SID}_execute_critique_verdict.json"


def attempt(n):
    return f"{RESOURCES}/execute/{SID}/attempt-{n}/"


def seed_steps(*texts):
    return [{"step": text} for text in texts]


PLAN_STEPS = [
    {"step": "Open orders", "expected_result": "The list shows"},
    {"step": "Scroll to the total", "expected_result": "The total shows"},
]


def scenario(**extra):
    return {
        "id": SID,
        "title": "Orders",
        "data": ["one order"],
        "steps": PLAN_STEPS,
        **extra,
    }


SEEDED_STEPS = seed_steps("Sign in", "Open orders")


def seeded(status="created", steps=SEEDED_STEPS, **status_extra):
    return {
        "seeded_data_status": {"status": status, **status_extra},
        "scenario": {"id": SID, "steps": list(steps)},
        "seeded_data": {"accounts": [], "entities": []},
    }


def result(**extra):
    return {
        "status": "passed",
        "reason": None,
        "blocked_by": None,
        "message": None,
        "steps": [
            {
                "step_number": 1,
                "expected_result": "The list shows",
                "verdict": "pass",
                "surface": "web",
            },
            {
                "step_number": 2,
                "expected_result": "The total shows",
                "verdict": "pass",
                "surface": "web",
            },
        ],
        "failure_reviews": [],
        "observations": "",
        "video": "orders.webm",
        "device": {"viewport": "desktop"},
        **extra,
    }


def verdict(mode, decision="accept", rationale="Looks right.", **extra):
    return {
        "schema_version": 2,
        "mode": mode,
        "scenario_id": SID,
        "decision": decision,
        "rationale": rationale,
        **extra,
    }


class FakeS3:
    """Objects by URI; a URI ending in `/` downloads every object under it."""

    def __init__(self, objects):
        self.objects = dict(objects)
        self.calls = []

    def download(self, uri, path):
        self.calls.append(uri)
        if uri.endswith("/"):
            path.mkdir(parents=True, exist_ok=True)
            for key, body in self.objects.items():
                if key.startswith(uri):
                    target = path / key[len(uri) :]
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_text(self.text(body))
            return
        if uri not in self.objects:
            raise ValueError(f"no such object {uri}")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(self.text(self.objects[uri]))

    def list_attempts(self, folder):
        found = set()
        for key in self.objects:
            if key.startswith(folder):
                head = key[len(folder) :].split("/", 1)[0]
                if head.startswith("attempt-"):
                    found.add(int(head.split("-", 1)[1]))
        return sorted(found)

    @staticmethod
    def text(body):
        return body if isinstance(body, str) else json.dumps(body)


class MergeCase(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.plan_dir = Path(self.tmp.name) / "PR_1"
        self.plan_dir.mkdir()

    def run_merge(
        self, objects, entry=None, plan_scenarios=None, plan_extra=None, context=None
    ):
        objects = dict(objects)
        objects.setdefault(
            CONTEXT["plan_uri"],
            {"scenarios": plan_scenarios or [scenario()], **(plan_extra or {})},
        )
        self.s3 = FakeS3(objects)
        coordination = {"scenarios": {SID: entry}} if entry is not None else {}
        out = merge_test_run.merge(
            CONTEXT if context is None else context,
            coordination,
            self.plan_dir,
            self.s3.download,
            self.s3.list_attempts,
        )
        self.out = out
        if out["status"] != "ready":
            return None, None
        run = json.loads((self.plan_dir / "test_run.json").read_text())
        plan = json.loads((self.plan_dir / "test_plan.json").read_text())
        return run, plan

    def row(self, *args, **kwargs):
        run, plan = self.run_merge(*args, **kwargs)
        self.assertEqual(1, len(run["scenarios"]))
        return run["scenarios"][0], plan["scenarios"][0]

    def executed(self, res=None, resolved=None, prefix_n=1, **objects):
        """Objects for one Execute run at attempt `prefix_n`, with its resolved.json."""
        res = result() if res is None else res
        resolved_uri = f"{attempt(1)}resolved.json"
        res = {"resolved_uri": resolved_uri, **res}
        base = {
            f"{attempt(prefix_n)}result.json": res,
            f"{attempt(prefix_n)}orders.webm": "video",
            resolved_uri: (
                resolved
                if resolved is not None
                else {"seeded_uri": ORIGINAL, "scenario": None}
            ),
            ORIGINAL: seeded(),
        }
        base.update(objects)
        return base

    def entry(self, prefix_n=1, **extra):
        return {
            "execute_attempt_prefix": attempt(prefix_n),
            "critique_uris": [],
            "final_critique_decision": {"seed": "none", "execute": "none"},
            "retried": False,
            **extra,
        }


class GateTests(MergeCase):
    def test_a_plan_that_does_not_download_blocks(self):
        s3 = FakeS3({})
        out = merge_test_run.merge(
            CONTEXT, {}, self.plan_dir, s3.download, s3.list_attempts
        )
        self.assertEqual("blocked", out["status"])
        self.assertFalse((self.plan_dir / "test_run.json").exists())

    def test_run_json_and_checkout_gate(self):
        self.assertEqual(
            "run.json is missing or unreadable", merge_test_run.gate(None, SHA)
        )
        self.assertEqual(
            "the checkout is not at source_sha", merge_test_run.gate(CONTEXT, "b" * 40)
        )
        self.assertEqual(
            "run.json has no plan_uri",
            merge_test_run.gate({**CONTEXT, "plan_uri": ""}, SHA),
        )
        self.assertIsNone(merge_test_run.gate(CONTEXT, SHA))

    def test_main_prints_blocked_and_exits_one_on_a_failed_gate(self):
        run_json = Path(self.tmp.name) / "run.json"
        run_json.write_text(json.dumps({**CONTEXT, "plan_dir": str(self.plan_dir)}))
        coordination = Path(self.tmp.name) / "coordination.json"
        coordination.write_text("{}")
        stdout = io.StringIO()
        with mock.patch.object(merge_test_run, "checkout_sha", return_value="b" * 40):
            with redirect_stdout(stdout):
                code = merge_test_run.main(
                    ["--run-json", str(run_json), "--coordination", str(coordination)]
                )
        self.assertEqual(1, code)
        self.assertEqual("blocked", json.loads(stdout.getvalue())["status"])

    def test_every_other_download_may_be_missing(self):
        run, plan = self.run_merge({}, plan_scenarios=[scenario(data=[])])
        self.assertEqual("ready", self.out["status"])
        self.assertIn(
            f"{RESOURCES}/plan/pr_context.json", self.out["missing_downloads"]
        )
        self.assertEqual(["orders"], [row["id"] for row in run["scenarios"]])
        self.assertEqual({"scenarios"}, set(run))

    def test_a_failed_attempt_listing_is_a_missing_download(self):
        def failing_list(folder):
            raise SystemExit(f"aws s3 ls {folder} failed")

        s3 = FakeS3({CONTEXT["plan_uri"]: {"scenarios": [scenario(data=[])]}})
        out = merge_test_run.merge(
            CONTEXT, {}, self.plan_dir, s3.download, failing_list
        )
        self.assertEqual("ready", out["status"])
        self.assertIn(f"{RESOURCES}/execute/{SID}/", out["missing_downloads"])

    def test_a_dot_dot_id_is_kept_unmerged_and_clears_nothing(self):
        marker = self.plan_dir / "run" / "other" / "result.json"
        marker.parent.mkdir(parents=True)
        marker.write_text("{}")
        dots = scenario(id="..")
        run, plan = self.run_merge({}, plan_scenarios=[dots])
        self.assertEqual([], run["scenarios"])
        self.assertEqual([dots], plan["scenarios"])
        self.assertTrue(marker.is_file())
        self.assertFalse(merge_test_run.safe_id("."))


class BlockedRowTests(MergeCase):
    def test_a_plan_blocked_scenario_is_blocked_with_its_sentence(self):
        planned = scenario(blocked_reason="Needs a person: approve the order.")
        row, plan_entry = self.row({}, self.entry(), plan_scenarios=[planned])
        self.assertEqual("blocked", row["status"])
        self.assertEqual("Needs a person: approve the order.", row["message"])
        self.assertEqual(
            ("scenario", "unreachable"), (row["blocked_by"], row["reason"])
        )
        self.assertEqual(
            [
                {
                    "step_number": 1,
                    "expected_result": "The list shows",
                    "verdict": "blocked",
                },
                {
                    "step_number": 2,
                    "expected_result": "The total shows",
                    "verdict": "blocked",
                },
            ],
            row["steps"],
        )
        self.assertNotIn("seeded_data_status", plan_entry)
        self.assertFalse(
            any(uri.endswith("_seeded_scenario.json") for uri in self.s3.calls)
        )
        self.assertFalse(any("/execute/" in uri for uri in self.s3.calls))

    def test_a_blocked_seeded_file_maps_reason_blocked_by_and_cause(self):
        blocked = seeded(
            "blocked",
            reason="ERROR: no brand",
            blocked_by="data_seeder",
            blocked_cause="missing_capability",
        )
        row, plan_entry = self.row(
            {ORIGINAL: blocked}, self.entry(execute_attempt_prefix="none")
        )
        self.assertEqual("ERROR: no brand", row["message"])
        self.assertEqual(
            ("data_seeder", "missing_capability"), (row["blocked_by"], row["reason"])
        )
        self.assertEqual(
            blocked["seeded_data_status"], plan_entry["seeded_data_status"]
        )
        self.assertEqual(PLAN_STEPS, plan_entry["steps"])

    def test_a_blocked_seeded_file_without_a_pair_is_data_seeder_seed_failed(self):
        row, _ = self.row(
            {ORIGINAL: seeded("blocked", reason="ERROR: timeout")},
            self.entry(execute_attempt_prefix="none"),
        )
        self.assertEqual(
            ("data_seeder", "seed_failed"), (row["blocked_by"], row["reason"])
        )

    def test_no_seeded_file_is_seed_blocked_and_marks_the_plan(self):
        row, plan_entry = self.row({}, self.entry(execute_attempt_prefix="none"))
        self.assertEqual("blocked", row["status"])
        self.assertEqual(
            ("data_seeder", "seed_failed"), (row["blocked_by"], row["reason"])
        )
        self.assertEqual("No seeded data was recorded", row["message"])
        self.assertEqual(
            {"status": "blocked", "reason": "No seeded data was recorded"},
            plan_entry["seeded_data_status"],
        )
        self.assertEqual(["blocked", "blocked"], [c["verdict"] for c in row["steps"]])

    def test_empty_data_without_execute_is_no_evidence_not_seed_blocked(self):
        row, plan_entry = self.row(
            {},
            self.entry(execute_attempt_prefix="none"),
            plan_scenarios=[scenario(data=[])],
        )
        self.assertEqual(
            ("No Execute evidence was recorded", "infra", "setup"),
            (row["message"], row["blocked_by"], row["reason"]),
        )
        self.assertNotIn("seeded_data_status", plan_entry)

    def test_no_evidence_takes_a_blocked_slim_return(self):
        slim = {
            "status": "blocked",
            "blocked_by": "infra",
            "reason": "build_failed",
            "message": "The brand-portal build failed",
        }
        row, _ = self.row(
            {},
            self.entry(execute_attempt_prefix="none", execute_return=slim),
            plan_scenarios=[scenario(data=[])],
        )
        self.assertEqual(
            ("The brand-portal build failed", "infra", "build_failed"),
            (row["message"], row["blocked_by"], row["reason"]),
        )

    def test_no_evidence_ignores_a_slim_return_that_is_not_blocked(self):
        slim = {"status": "failed", "reason": "criteria_not_met", "message": "x"}
        row, _ = self.row(
            {},
            self.entry(prefix_n=3, execute_return=slim),
            plan_scenarios=[scenario(data=[])],
        )
        self.assertEqual(("infra", "setup"), (row["blocked_by"], row["reason"]))
        self.assertEqual("No Execute evidence was recorded", row["message"])


class ExecuteRowTests(MergeCase):
    def test_execute_fields_are_copied_unchanged(self):
        res = result(
            status="failed",
            reason="criteria_not_met",
            steps=[
                {
                    "step_number": 1,
                    "expected_result": "The list shows",
                    "verdict": "fail",
                    "surface": "web",
                },
                {
                    "step_number": 2,
                    "expected_result": "The total shows",
                    "verdict": "pass",
                    "surface": "web",
                },
            ],
            failure_reviews=[{"check_id": 1, "classification": "confirmed_defect"}],
            observations="Slow load.",
        )
        row, _ = self.row(self.executed(res), self.entry())
        for field in (
            "status",
            "reason",
            "blocked_by",
            "message",
            "failure_reviews",
            "steps",
        ):
            self.assertEqual(res[field], row[field], field)
        self.assertEqual("orders.webm", row["video"])
        self.assertEqual({"viewport": "desktop"}, row["device"])
        self.assertEqual("Slow load.", row["observations"])
        self.assertTrue((self.plan_dir / "run" / SID / "orders.webm").is_file())

    def test_a_blocked_result_turns_its_judged_steps_blocked(self):
        res = result(
            status="blocked",
            reason="data_incorrect",
            blocked_by="data_seeder",
            message="fixture_orders: only one order was listed, so no total row.",
            steps=[
                {
                    "step_number": 1,
                    "expected_result": "The list shows",
                    "verdict": "pass",
                    "surface": "web",
                    "evidence": "The list opened.",
                },
                {
                    "step_number": 2,
                    "expected_result": "The total shows",
                    "verdict": "blocked",
                    "surface": "web",
                    "evidence": "No total row to check.",
                },
            ],
        )
        row, _ = self.row(self.executed(res), self.entry())
        self.assertEqual(
            [
                {
                    **res["steps"][0],
                    "verdict": "blocked",
                    "evidence": "Was pass before the block "
                    "(data_seeder: data_incorrect); not trusted. The list opened.",
                },
                res["steps"][1],
            ],
            row["steps"],
        )
        for field in ("status", "reason", "blocked_by", "message"):
            self.assertEqual(res[field], row[field], field)
        _, problems, _ = check_report.v3_problems(self.plan_dir, "run1", None)
        self.assertEqual([], problems)

    def test_a_judged_step_without_evidence_gets_only_its_verdict(self):
        res = result(status="blocked", reason="timeout", blocked_by="infra")
        res["steps"][1]["verdict"] = "fail"
        row, _ = self.row(self.executed(res), self.entry())
        self.assertEqual(
            ["blocked", "blocked"], [step["verdict"] for step in row["steps"]]
        )
        self.assertEqual(
            "Was fail before the block (infra: timeout); not trusted.",
            row["steps"][1]["evidence"],
        )

    def test_a_judged_step_on_a_row_without_a_cause_names_none(self):
        res = result(status="blocked")
        row, _ = self.row(self.executed(res), self.entry())
        self.assertEqual(
            "Was pass before the block; not trusted.", row["steps"][0]["evidence"]
        )

    def test_judged_steps_of_a_row_that_is_not_blocked_are_unchanged(self):
        res = result(status="inconclusive", reason="inconclusive", message="No toast.")
        res["steps"][1]["verdict"] = "inconclusive"
        row, _ = self.row(self.executed(res), self.entry())
        self.assertEqual(res["steps"], row["steps"])

    def test_a_null_video_is_left_off_and_missing_observations_start_empty(self):
        res = result(video=None)
        del res["observations"]
        row, _ = self.row(self.executed(res), self.entry())
        self.assertNotIn("video", row)
        self.assertEqual("", row["observations"])

    def test_only_the_passed_prefix_is_loaded(self):
        objects = self.executed(prefix_n=1)
        objects[f"{attempt(2)}result.json"] = result(status="failed")
        row, _ = self.row(objects, self.entry(prefix_n=1))
        self.assertEqual("passed", row["status"])
        self.assertNotIn(attempt(2), self.s3.calls)

    def test_a_passed_none_means_no_execute_evidence(self):
        objects = self.executed()
        row, _ = self.row(objects, self.entry(execute_attempt_prefix="none"))
        self.assertEqual("blocked", row["status"])
        self.assertFalse(any("/execute/" in uri for uri in self.s3.calls))

    def test_without_critique_fields_the_highest_attempt_is_loaded(self):
        objects = self.executed(prefix_n=3)
        objects[f"{attempt(2)}result.json"] = result(status="failed")
        row, _ = self.row(objects, {})
        self.assertEqual("passed", row["status"])
        self.assertIn(attempt(3), self.s3.calls)

    def test_the_resolved_scenario_replaces_the_plan_entry(self):
        revised = scenario(
            title="Orders, revised", steps=seed_steps("Sign in", "Open orders v2")
        )
        objects = self.executed(
            resolved={"seeded_uri": SEED_RESEED, "scenario": revised},
            **{SEED_RESEED: seeded(steps=seed_steps("Sign in", "Seeded steps"))},
        )
        _, plan_entry = self.row(objects, self.entry(retried=True))
        self.assertEqual("Orders, revised", plan_entry["title"])
        self.assertEqual(seed_steps("Sign in", "Open orders v2"), plan_entry["steps"])
        self.assertEqual("created", plan_entry["seeded_data_status"]["status"])
        saved = json.loads(
            (self.plan_dir / "seeded" / f"{SID}_seeded_scenario.json").read_text()
        )
        self.assertEqual(
            seed_steps("Sign in", "Seeded steps"), saved["scenario"]["steps"]
        )

    def test_a_created_seeded_file_without_an_overlay_sets_the_steps(self):
        res = result()
        objects = {f"{attempt(1)}result.json": res, ORIGINAL: seeded()}
        _, plan_entry = self.row(objects, self.entry())
        self.assertEqual(seed_steps("Sign in", "Open orders"), plan_entry["steps"])
        self.assertEqual({"status": "created"}, plan_entry["seeded_data_status"])

    def test_an_execute_result_wins_over_a_missing_seeded_file(self):
        objects = self.executed()
        del objects[ORIGINAL]
        row, plan_entry = self.row(objects, self.entry())
        self.assertEqual("passed", row["status"])
        self.assertEqual("blocked", plan_entry["seeded_data_status"]["status"])


class SeededFileChoiceTests(MergeCase):
    def saved_steps(self):
        path = self.plan_dir / "seeded" / f"{SID}_seeded_scenario.json"
        return [
            step["step"] for step in json.loads(path.read_text())["scenario"]["steps"]
        ]

    def objects(self):
        return {
            ORIGINAL: seeded(steps=seed_steps("original")),
            SEED_RESEED: seeded(steps=seed_steps("seed reseed")),
            EXECUTE_RESEED: seeded(steps=seed_steps("execute reseed")),
        }

    def test_retried_without_execute_reads_the_seed_reseed_file(self):
        self.row(
            self.objects(), self.entry(execute_attempt_prefix="none", retried=True)
        )
        self.assertEqual(["seed reseed"], self.saved_steps())

    def test_not_retried_reads_the_original_even_when_a_reseed_exists(self):
        self.row(self.objects(), self.entry(execute_attempt_prefix="none"))
        self.assertEqual(["original"], self.saved_steps())

    def test_without_critique_fields_the_seed_reseed_file_wins_when_it_exists(self):
        self.row(self.objects(), {})
        self.assertEqual(["seed reseed"], self.saved_steps())
        objects = self.objects()
        del objects[SEED_RESEED]
        self.row(objects, {})
        self.assertEqual(["original"], self.saved_steps())

    def test_execute_reads_the_seeded_file_its_resolved_json_names(self):
        objects = self.executed(
            resolved={"seeded_uri": EXECUTE_RESEED, "scenario": None},
            **self.objects(),
        )
        self.row(objects, self.entry())
        self.assertEqual(["execute reseed"], self.saved_steps())


class CritiqueTests(MergeCase):
    def test_relabel_replaces_the_result_fields_with_revised_result(self):
        revised = {
            "status": "inconclusive",
            "reason": "inconclusive",
            "blocked_by": None,
            "message": "The toast was not captured",
            "steps": [
                {
                    "step_number": 1,
                    "expected_result": "The list shows",
                    "verdict": "pass",
                },
                {
                    "step_number": 2,
                    "expected_result": "The total shows",
                    "verdict": "inconclusive",
                },
            ],
        }
        objects = self.executed(
            result(status="failed", reason="criteria_not_met"),
            **{
                EXECUTE_VERDICT: verdict(
                    "execute", "relabel", "Timing.", revised_result=revised
                )
            },
        )
        row, _ = self.row(
            objects,
            self.entry(
                critique_uris=[EXECUTE_VERDICT],
                final_critique_decision={"seed": "none", "execute": "relabel"},
            ),
        )
        for field, value in revised.items():
            self.assertEqual(value, row[field], field)
        self.assertEqual("orders.webm", row["video"])

    def test_a_relabel_to_blocked_makes_its_judged_steps_blocked(self):
        revised = {
            "status": "blocked",
            "reason": "data_incorrect",
            "blocked_by": "data_seeder",
            "message": "The seeded list was empty",
            "steps": [
                {
                    "step_number": 1,
                    "expected_result": "The list shows",
                    "verdict": "pass",
                    "evidence": "List visible.",
                },
                {
                    "step_number": 2,
                    "expected_result": "The total shows",
                    "verdict": "blocked",
                },
            ],
        }
        objects = self.executed(
            result(status="failed", reason="criteria_not_met"),
            **{
                EXECUTE_VERDICT: verdict(
                    "execute", "relabel", "Bad seed.", revised_result=revised
                )
            },
        )
        row, _ = self.row(
            objects,
            self.entry(
                critique_uris=[EXECUTE_VERDICT],
                final_critique_decision={"seed": "none", "execute": "relabel"},
            ),
        )
        self.assertEqual("blocked", row["status"])
        self.assertEqual(["blocked", "blocked"], [s["verdict"] for s in row["steps"]])
        self.assertEqual(
            "Was pass before the block (data_seeder: data_incorrect); not trusted. "
            "List visible.",
            row["steps"][0]["evidence"],
        )

    def test_revised_result_is_ignored_unless_the_decision_is_relabel(self):
        revised = {"status": "passed", "steps": []}
        objects = self.executed(
            result(status="failed", reason="criteria_not_met"),
            **{EXECUTE_VERDICT: verdict("execute", "relabel", revised_result=revised)},
        )
        row, _ = self.row(
            objects,
            self.entry(
                critique_uris=[EXECUTE_VERDICT],
                final_critique_decision={"seed": "none", "execute": "accept"},
            ),
        )
        self.assertEqual("failed", row["status"])

    def test_rationales_append_seed_then_execute(self):
        objects = self.executed(
            result(observations="Slow load."),
            **{
                SEED_VERDICT: verdict("seed", rationale="Seed was fine."),
                EXECUTE_VERDICT: verdict("execute", rationale=" Run was fine.\n"),
            },
        )
        row, _ = self.row(
            objects, self.entry(critique_uris=[EXECUTE_VERDICT, SEED_VERDICT])
        )
        self.assertEqual(
            "Slow load. — Critique: Seed was fine. — Critique: Run was fine.",
            row["observations"],
        )

    def test_a_rationale_on_empty_observations_has_no_separator(self):
        objects = self.executed(
            result(observations=""),
            **{EXECUTE_VERDICT: verdict("execute", rationale="Run was fine.")},
        )
        row, _ = self.row(objects, self.entry(critique_uris=[EXECUTE_VERDICT]))
        self.assertEqual("Critique: Run was fine.", row["observations"])

    def test_a_blank_rationale_and_the_plan_critique_add_nothing(self):
        plan_verdict = f"{RESOURCES}/critique/plan_critique_verdict.json"
        objects = self.executed(
            result(observations="Note."),
            **{
                EXECUTE_VERDICT: verdict("execute", rationale="  "),
                plan_verdict: {**verdict("plan"), "scenario_id": None},
            },
        )
        row, _ = self.row(
            objects, self.entry(critique_uris=[plan_verdict, EXECUTE_VERDICT])
        )
        self.assertEqual("Note.", row["observations"])

    def test_a_seed_blocked_row_gets_the_seed_rationale(self):
        objects = {
            ORIGINAL: seeded("blocked", reason="ERROR: no brand"),
            SEED_VERDICT: verdict("seed", rationale="A real block."),
        }
        row, _ = self.row(
            objects,
            self.entry(execute_attempt_prefix="none", critique_uris=[SEED_VERDICT]),
        )
        self.assertEqual("Critique: A real block.", row["observations"])

    def test_critique_decisions_come_from_final_critique_decision(self):
        objects = self.executed(
            **{EXECUTE_VERDICT: verdict("execute", decision="patch_plan")}
        )
        row, _ = self.row(
            objects,
            self.entry(
                critique_uris=[EXECUTE_VERDICT],
                final_critique_decision={"seed": "reseed", "execute": "accept"},
            ),
        )
        self.assertEqual(
            {"seed": "reseed", "execute": "accept"}, row["critique_decisions"]
        )

    def test_missing_or_unknown_decisions_are_none(self):
        row, _ = self.row(
            self.executed(), self.entry(final_critique_decision={"seed": "x"})
        )
        self.assertEqual({"seed": "none", "execute": "none"}, row["critique_decisions"])
        row, _ = self.row(self.executed(), {})
        self.assertEqual({"seed": "none", "execute": "none"}, row["critique_decisions"])

    def test_without_execute_the_seed_verdict_revised_scenario_is_the_plan_entry(self):
        revised = scenario(title="Orders, revised")
        objects = {
            SEED_RESEED: seeded(steps=seed_steps("seed reseed")),
            SEED_VERDICT: verdict("seed", "reseed", revised_scenario=revised),
        }
        for entry in (
            self.entry(
                execute_attempt_prefix="none",
                critique_uris=[SEED_VERDICT],
                retried=True,
            ),
            {},
        ):
            _, plan_entry = self.row(objects, entry)
            self.assertEqual("Orders, revised", plan_entry["title"])
            self.assertEqual(seed_steps("seed reseed"), plan_entry["steps"])

    def test_with_execute_the_resolved_scenario_wins_over_the_revised_scenario(self):
        revised = scenario(title="Orders, revised")
        resolved = scenario(title="Orders, resolved")
        objects = self.executed(
            resolved={"seeded_uri": ORIGINAL, "scenario": resolved},
            **{SEED_VERDICT: verdict("seed", "reseed", revised_scenario=revised)},
        )
        for entry in (self.entry(critique_uris=[SEED_VERDICT]), {}):
            _, plan_entry = self.row(objects, entry)
            self.assertEqual("Orders, resolved", plan_entry["title"])
        del objects[f"{attempt(1)}resolved.json"]
        _, plan_entry = self.row(objects, {})
        self.assertEqual("Orders", plan_entry["title"])

    def test_without_critique_fields_the_fixed_verdict_files_apply(self):
        revised = {"status": "passed", "steps": []}
        objects = self.executed(
            result(status="failed", reason="criteria_not_met", observations=""),
            **{
                EXECUTE_VERDICT: verdict(
                    "execute", "relabel", "Timing.", revised_result=revised
                )
            },
        )
        row, _ = self.row(objects, {})
        self.assertEqual("passed", row["status"])
        self.assertEqual("Critique: Timing.", row["observations"])
        objects[EXECUTE_VERDICT] = verdict("execute", revised_result=revised)
        row, _ = self.row(objects, {})
        self.assertEqual("failed", row["status"])

    def test_critique_frames_download_into_the_plan_dir(self):
        frame = f"{RESOURCES}/critique/{SID}/01_toast.frame.png"
        self.row(self.executed(**{frame: "png"}), self.entry())
        self.assertTrue(
            (self.plan_dir / "critique" / SID / "01_toast.frame.png").is_file()
        )


NOTE = {
    "target_skill": "agentic-testing-test-case-generator",
    "rule": "Observable",
    "suggestion": "Check what covers an element before planning a tap on it.",
}
CLAIM = {
    "claim": "Tapping the backdrop closes the menu.",
    "code_does": "A sheet covers the backdrop on phones (MenuSheet.tsx:30).",
    "consequence": None,
}


class CritiqueNoteTests(MergeCase):
    def test_seed_then_execute_skill_notes_reach_the_row(self):
        row, _ = self.row(
            self.executed(
                **{
                    SEED_VERDICT: verdict("seed", suggested_skill_fix=[NOTE]),
                    EXECUTE_VERDICT: verdict(
                        "execute",
                        suggested_skill_fix=[dict(NOTE, rule="Steps trace")],
                    ),
                }
            )
        )
        self.assertEqual(
            [
                {"mode": "seed", **NOTE},
                {"mode": "execute", **dict(NOTE, rule="Steps trace")},
            ],
            row["skill_notes"],
        )

    def test_no_note_leaves_the_field_out(self):
        single = {"target_skill": "agentic-testing-seed", "suggestion": "Retry."}
        no_rule = {k: v for k, v in NOTE.items() if k != "rule"}
        for fix in (None, [], [{"target_skill": "x"}], [no_rule], single, "text"):
            with self.subTest(fix=fix):
                row, _ = self.row(
                    self.executed(
                        **{EXECUTE_VERDICT: verdict("execute", suggested_skill_fix=fix)}
                    )
                )
                self.assertNotIn("skill_notes", row)

    def test_a_plan_blocked_row_gets_its_seed_notes(self):
        row, _ = self.row(
            {SEED_VERDICT: verdict("seed", suggested_skill_fix=[NOTE])},
            plan_scenarios=[scenario(blocked_reason="Needs a person: x")],
        )
        self.assertEqual([{"mode": "seed", **NOTE}], row["skill_notes"])

    def test_plan_critique_notes_go_on_the_run(self):
        plan_verdict = f"{RESOURCES}/critique/plan_critique_verdict.json"
        run, _ = self.run_merge(
            self.executed(
                **{plan_verdict: dict(verdict("plan"), suggested_skill_fix=[NOTE])}
            )
        )
        self.assertEqual([{"mode": "plan", **NOTE}], run["skill_notes"])
        run, _ = self.run_merge(self.executed())
        self.assertNotIn("skill_notes", run)

    def test_execute_discrepancies_join_the_plans_once(self):
        planned = {"claim": "Save is disabled.", "code_does": "It is not."}
        verdicts = {
            EXECUTE_VERDICT: verdict(
                "execute",
                "patch_plan",
                discrepancies=[CLAIM, dict(CLAIM), {"claim": "No code_does"}],
            )
        }
        _, plan = self.run_merge(
            self.executed(**verdicts), plan_extra={"discrepancies": [planned]}
        )
        self.assertEqual([planned, CLAIM], plan["discrepancies"])

    def test_without_execute_discrepancies_the_plan_list_is_unchanged(self):
        _, plan = self.run_merge(self.executed())
        self.assertNotIn("discrepancies", plan)


class ShadowModeTests(MergeCase):
    def shadow_objects(self):
        plan_verdict = f"{RESOURCES}/critique/plan_critique_verdict.json"
        return self.executed(
            result(status="failed", reason="criteria_not_met", observations="Slow."),
            **{
                plan_verdict: dict(verdict("plan"), suggested_skill_fix=[NOTE]),
                SEED_VERDICT: verdict(
                    "seed", rationale="Seed was fine.", suggested_skill_fix=[NOTE]
                ),
                EXECUTE_VERDICT: verdict(
                    "execute",
                    "relabel",
                    "Timing.",
                    suggested_skill_fix=[NOTE],
                    discrepancies=[CLAIM],
                    revised_result={"status": "passed", "steps": []},
                ),
            },
        )

    def shadow_entry(self):
        return self.entry(
            critique_uris=[SEED_VERDICT, EXECUTE_VERDICT],
            final_critique_decision={"seed": "accept", "execute": "accept"},
        )

    def test_without_critique_apply_the_report_gets_no_critique_output(self):
        shadow = {k: v for k, v in CONTEXT.items() if k != "critique_apply"}
        for context in (shadow, dict(shadow, critique_apply=False)):
            with self.subTest(context=context):
                run, plan = self.run_merge(
                    self.shadow_objects(), self.shadow_entry(), context=context
                )
                row = run["scenarios"][0]
                self.assertNotIn("skill_notes", run)
                self.assertNotIn("skill_notes", row)
                self.assertEqual("Slow.", row["observations"])
                self.assertNotIn("discrepancies", plan)
                self.assertEqual("failed", row["status"])
                self.assertEqual(
                    {"seed": "accept", "execute": "accept"}, row["critique_decisions"]
                )

    def test_without_critique_apply_a_seed_revised_scenario_is_not_the_plan_entry(self):
        objects = {
            SEED_VERDICT: verdict(
                "seed",
                "reseed",
                revised_scenario=scenario(title="Orders, revised"),
            )
        }
        entry = self.entry(execute_attempt_prefix="none", critique_uris=[SEED_VERDICT])
        shadow = dict(CONTEXT, critique_apply=False)
        run, plan = self.run_merge(objects, entry, context=shadow)
        self.assertEqual("Orders", plan["scenarios"][0]["title"])
        run, plan = self.run_merge(objects, entry)
        self.assertEqual("Orders, revised", plan["scenarios"][0]["title"])

    def test_with_critique_apply_the_report_gets_critique_output(self):
        run, plan = self.run_merge(self.shadow_objects(), self.shadow_entry())
        row = run["scenarios"][0]
        self.assertEqual([{"mode": "plan", **NOTE}], run["skill_notes"])
        self.assertEqual(
            [{"mode": "seed", **NOTE}, {"mode": "execute", **NOTE}],
            row["skill_notes"],
        )
        self.assertEqual(
            "Slow. — Critique: Seed was fine. — Critique: Timing.",
            row["observations"],
        )
        self.assertEqual([CLAIM], plan["discrepancies"])


class PlanMarkingTests(MergeCase):
    def test_only_seeded_unblocked_scenarios_are_marked(self):
        scenarios = [
            scenario(),
            {**scenario(id="empty", data=[])},
            {**scenario(id="planned_block", blocked_reason="Needs a person: x")},
        ]
        run, plan = self.run_merge(
            {ORIGINAL: seeded()},
            {
                "execute_attempt_prefix": "none",
                "critique_uris": [],
                "final_critique_decision": {},
                "retried": False,
            },
            plan_scenarios=scenarios,
        )
        by_id = {entry["id"]: entry for entry in plan["scenarios"]}
        self.assertEqual({"status": "created"}, by_id[SID]["seeded_data_status"])
        self.assertNotIn("seeded_data_status", by_id["empty"])
        self.assertNotIn("seeded_data_status", by_id["planned_block"])
        self.assertEqual(
            [SID, "empty", "planned_block"], [row["id"] for row in run["scenarios"]]
        )
        self.assertFalse((self.plan_dir / "test_plan.seeded.json").exists())

    def test_other_plan_fields_are_kept(self):
        _, plan = self.run_merge(
            self.executed(), self.entry(), plan_extra={"plan_summary": "Adds orders."}
        )
        self.assertEqual("Adds orders.", plan["plan_summary"])


if __name__ == "__main__":
    unittest.main()
