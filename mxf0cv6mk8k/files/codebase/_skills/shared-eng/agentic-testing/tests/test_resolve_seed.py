#!/usr/bin/env python3
import importlib.util
import io
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "resolve_seed.py"
SPEC = importlib.util.spec_from_file_location("resolve_seed", SCRIPT)
resolve_seed = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(resolve_seed)

PREFIX = "s3://bucket/test-artifacts/frontend/run1"
CONTEXT = {
    "run_prefix": PREFIX,
    "resources_prefix": f"{PREFIX}/resources",
    "plan_uri": f"{PREFIX}/test_plan.json",
}
VERDICT_URI = f"{PREFIX}/resources/critique/orders_list_seed_critique_verdict.json"
SEED_VERDICT_URI = VERDICT_URI
SEED_RESEED_URI = f"{PREFIX}/orders_list_seeded_scenario_critique_reseed_seed.json"
EXECUTE_RESEED_URI = (
    f"{PREFIX}/orders_list_seeded_scenario_critique_reseed_execute.json"
)
REVIEWED_RESULT_URI = f"{PREFIX}/resources/execute/orders_list/attempt-1/result.json"
REVIEWED_RESOLVED_URI = (
    f"{PREFIX}/resources/execute/orders_list/attempt-1/resolved.json"
)
RESEED_URIS = {"seed": SEED_RESEED_URI, "execute": EXECUTE_RESEED_URI}


def step(text):
    return {
        "step": text,
        "expected_result": f"{text} shows the orders",
        "step_evidence": "OrdersPage.tsx:12",
        "expected_result_evidence": "OrdersTable.tsx:40",
    }


ENTRY = {
    "id": "orders_list",
    "mutates": False,
    "data": ["one order"],
    "steps": [step("Open")],
}
PLAN = {"scenarios": [ENTRY]}


def verdict(mode="seed", decision="reseed", **extra):
    doc = {
        "schema_version": 2,
        "mode": mode,
        "scenario_id": "orders_list",
        "decision": decision,
        "rationale": "A sibling set the minimum through the product options API.",
        "needs_reseed": decision == "reseed",
        "revised_scenario": None,
        "prior_last_attempt": 1 if mode == "execute" else None,
    }
    doc.update(extra)
    return doc


class BuildTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.work = Path(tmp.name)
        self.files = {
            CONTEXT["plan_uri"]: PLAN,
            REVIEWED_RESULT_URI: {"resolved_uri": REVIEWED_RESOLVED_URI},
            REVIEWED_RESOLVED_URI: {
                "seeded_uri": f"{PREFIX}/orders_list_seeded_scenario.json",
                "critique_verdict_uri": None,
            },
        }

    def download(self, uri, path):
        if uri not in self.files:
            raise ValueError(f"downloading {uri} failed")
        path.parent.mkdir(parents=True, exist_ok=True)
        value = self.files[uri]
        path.write_text(value if isinstance(value, str) else json.dumps(value))

    def build(self, doc=None, context=CONTEXT):
        uri = None
        if doc is not None:
            uri = VERDICT_URI
            self.files[VERDICT_URI] = doc
        return resolve_seed.build(context, "orders_list", self.download, self.work, uri)

    def test_a_first_seed_runs_the_plan_entry_into_the_original_file(self):
        seed_input = self.build()

        self.assertEqual("ready", seed_input["status"])
        self.assertEqual(ENTRY, seed_input["scenario"])
        self.assertIsNone(seed_input["hint"])
        self.assertEqual(
            f"{PREFIX}/orders_list_seeded_scenario.json", seed_input["seeded_uri"]
        )
        self.assertIn("critique_verdict_uri", seed_input)
        self.assertIsNone(seed_input["critique_verdict_uri"])

    def test_a_verdict_seeds_into_its_mode_reseed_file_with_its_rationale_as_hint(
        self,
    ):
        for doc in (
            verdict(),
            verdict(mode="execute", decision="reseed"),
            verdict(mode="execute", decision="patch_plan", needs_reseed=True),
        ):
            with self.subTest(mode=doc["mode"], decision=doc["decision"]):
                seed_input = self.build(doc)
                self.assertEqual("ready", seed_input["status"])
                self.assertEqual(RESEED_URIS[doc["mode"]], seed_input["seeded_uri"])
                self.assertEqual(doc["mode"], seed_input["critique_mode"])
                self.assertEqual(doc["rationale"], seed_input["hint"])
                self.assertEqual(VERDICT_URI, seed_input["critique_verdict_uri"])

    def test_an_execute_reseed_seeds_the_seed_patch_the_reviewed_run_used(self):
        patched = {**ENTRY, "steps": [step("Open"), step("Scroll")]}
        self.files[SEED_VERDICT_URI] = verdict(
            decision="patch_plan", revised_scenario=patched
        )
        self.files[REVIEWED_RESOLVED_URI] = {
            "seeded_uri": SEED_RESEED_URI,
            "critique_verdict_uri": SEED_VERDICT_URI,
        }
        execute_uri = (
            f"{PREFIX}/resources/critique/orders_list_execute_critique_verdict.json"
        )
        self.files[execute_uri] = verdict(mode="execute", decision="reseed")
        seed_input = resolve_seed.build(
            CONTEXT, "orders_list", self.download, self.work, execute_uri
        )

        self.assertEqual("ready", seed_input["status"])
        self.assertEqual(patched, seed_input["scenario"])
        self.assertEqual(EXECUTE_RESEED_URI, seed_input["seeded_uri"])
        self.assertEqual("execute", seed_input["critique_mode"])

    def test_a_transient_seed_error_verdict_reseeds_without_a_hint(self):
        seed_input = self.build(verdict(category="transient_seed_error"))

        self.assertEqual("ready", seed_input["status"])
        self.assertEqual(SEED_RESEED_URI, seed_input["seeded_uri"])
        self.assertEqual(ENTRY, seed_input["scenario"])
        self.assertIsNone(seed_input["hint"])

    def test_a_patch_seeds_the_revised_scenario(self):
        patched = {**ENTRY, "steps": [step("Open"), step("Scroll")]}
        seed_input = self.build(
            verdict(decision="patch_plan", revised_scenario=patched)
        )

        self.assertEqual(patched, seed_input["scenario"])

    def test_a_bad_verdict_with_a_mode_blocks_but_keeps_its_mode_reseed_name(self):
        cases = {
            "wrong scenario": verdict(scenario_id="other"),
            "accept": verdict(decision="accept"),
            "execute patch without reseed": verdict(
                mode="execute", decision="patch_plan", needs_reseed=False
            ),
        }
        for name, doc in cases.items():
            with self.subTest(case=name):
                self.files.pop(VERDICT_URI, None)
                if doc is not None:
                    self.files[VERDICT_URI] = doc
                seed_input = resolve_seed.build(
                    CONTEXT, "orders_list", self.download, self.work, VERDICT_URI
                )
                self.assertEqual("blocked", seed_input["status"])
                self.assertTrue(seed_input["message"])
                self.assertEqual("setup", seed_input["reason"])
                self.assertEqual("infra", seed_input["blocked_by"])
                self.assertIsNone(seed_input["scenario"])
                self.assertEqual(RESEED_URIS[doc["mode"]], seed_input["seeded_uri"])
                self.assertEqual(doc["mode"], seed_input["critique_mode"])
                self.assertEqual(VERDICT_URI, seed_input["critique_verdict_uri"])

    def test_a_verdict_without_a_readable_mode_blocks_with_no_seeded_uri(self):
        for name, doc in {
            "missing": None,
            "not json": "{",
            "plan mode": verdict(mode="plan"),
            "no mode": verdict(mode=None),
        }.items():
            with self.subTest(case=name):
                self.files.pop(VERDICT_URI, None)
                if doc is not None:
                    self.files[VERDICT_URI] = doc
                seed_input = resolve_seed.build(
                    CONTEXT, "orders_list", self.download, self.work, VERDICT_URI
                )
                self.assertEqual("blocked", seed_input["status"])
                self.assertEqual("setup", seed_input["reason"])
                self.assertIsNone(seed_input["seeded_uri"])
                self.assertIsNone(seed_input["critique_mode"])

    def test_a_scenario_missing_from_the_plan_blocks(self):
        self.files[CONTEXT["plan_uri"]] = {"scenarios": [{**ENTRY, "id": "other"}]}
        seed_input = self.build()

        self.assertEqual("blocked", seed_input["status"])
        self.assertIn("not in test_plan.json", seed_input["message"])

    def test_a_run_json_without_a_plan_uri_blocks(self):
        for context in ({"run_prefix": PREFIX}, {**CONTEXT, "plan_uri": 3}, ["x"]):
            with self.subTest(context=context):
                seed_input = resolve_seed.build(
                    context, "orders_list", self.download, self.work, None
                )
                self.assertEqual("blocked", seed_input["status"])
                self.assertTrue(seed_input["message"])

    def test_a_missing_or_non_string_run_prefix_blocks_with_no_seeded_uri(self):
        for prefix in (None, 3, "", "/"):
            with self.subTest(run_prefix=prefix):
                context = {**CONTEXT, "run_prefix": prefix}
                seed_input = resolve_seed.build(
                    context, "orders_list", self.download, self.work, None
                )
                self.assertEqual("blocked", seed_input["status"])
                self.assertIn("run_prefix", seed_input["message"])
                self.assertIsNone(seed_input["seeded_uri"])

    def test_app_falls_back_to_the_plan_app(self):
        self.files[CONTEXT["plan_uri"]] = {**PLAN, "app": "brand-portal"}
        self.assertEqual("brand-portal", self.build()["app"])
        self.files[CONTEXT["plan_uri"]] = {
            "app": "brand-portal",
            "scenarios": [{**ENTRY, "app": "retailer"}],
        }
        self.assertEqual("retailer", self.build()["app"])

    def test_an_unreadable_run_json_blocks_without_a_seeded_uri(self):
        seed_input = resolve_seed.build(
            None, "orders_list", self.download, self.work, None, "no credentials"
        )

        self.assertEqual("blocked", seed_input["status"])
        self.assertIn("no credentials", seed_input["message"])
        self.assertIsNone(seed_input["seeded_uri"])


class HandoffTests(unittest.TestCase):
    def test_handoff_names_the_files_the_finders_read(self):
        text = (SCRIPT.parents[1] / "references" / "handoff.md").read_text()
        self.assertIn("_seeded_scenario_critique_reseed_<mode>.json", text)
        self.assertNotIn("_seeded_scenario_critique_reseed.json", text)
        self.assertIn('"schema_version": 2', text)
        for gone in (".rerun.json", ".reused.json"):
            self.assertNotIn(gone, text)


class MainTests(unittest.TestCase):
    def test_writes_seed_input_json_and_prints_its_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            run_json = work / "run.json"
            run_json.write_text(json.dumps(CONTEXT))
            files = {CONTEXT["plan_uri"]: PLAN, VERDICT_URI: verdict()}
            setup_run = mock.Mock()
            setup_run.run_id_from.return_value = "run1"
            setup_run.fetch.return_value = [run_json]
            setup_run.download.side_effect = lambda uri, path: path.write_text(
                json.dumps(files[uri])
            )
            with (
                mock.patch.object(
                    resolve_seed.rs, "load_setup_run", return_value=setup_run
                ),
                redirect_stdout(io.StringIO()) as out,
            ):
                code = resolve_seed.main(
                    [
                        "--run-context-uri", f"{PREFIX}/run.json",
                        "--scenario-id", "orders_list",
                        "--critique-verdict-uri", VERDICT_URI,
                        "--work-dir", str(work),
                    ]
                )  # fmt: skip
            path = Path(out.getvalue().strip())
            self.assertEqual(0, code)
            self.assertEqual(work / "seed_input.json", path)
            seed_input = json.loads(path.read_text())
        self.assertEqual("ready", seed_input["status"])
        self.assertEqual(SEED_RESEED_URI, seed_input["seeded_uri"])
        self.assertEqual("seed", seed_input["critique_mode"])
        self.assertEqual(VERDICT_URI, seed_input["critique_verdict_uri"])
        for gone in (
            "scenario_id",
            "seeded_name",
            "scenario_source",
        ):
            self.assertNotIn(gone, seed_input)


if __name__ == "__main__":
    unittest.main()
