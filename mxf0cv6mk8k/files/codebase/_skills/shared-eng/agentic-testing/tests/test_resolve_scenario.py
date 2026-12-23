#!/usr/bin/env python3
import importlib.util
import io
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "resolve_scenario.py"
SPEC = importlib.util.spec_from_file_location("resolve_scenario", SCRIPT)
resolve_scenario = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(resolve_scenario)

PREFIX = "s3://bucket/test-artifacts/frontend/run1"
CONTEXT = {
    "run_prefix": PREFIX,
    "resources_prefix": f"{PREFIX}/resources",
    "plan_uri": f"{PREFIX}/test_plan.json",
    "run_type": "PR",
    "timeouts_minutes": {"execute": 30},
}
SEEDED_URI = f"{PREFIX}/orders_list_seeded_scenario.json"
VERDICT_URI = f"{PREFIX}/resources/critique/orders_list_execute_critique_verdict.json"
SEED_VERDICT_URI = f"{PREFIX}/resources/critique/orders_list_seed_critique_verdict.json"
RESEED_URI = f"{PREFIX}/orders_list_seeded_scenario_critique_reseed_execute.json"
SEED_RESEED_URI = f"{PREFIX}/orders_list_seeded_scenario_critique_reseed_seed.json"
REVIEWED_RESULT_URI = f"{PREFIX}/resources/execute/orders_list/attempt-2/result.json"
REVIEWED_RESOLVED_URI = (
    f"{PREFIX}/resources/execute/orders_list/attempt-1/resolved.json"
)


def entry(**extra):
    return {
        "id": "orders_list",
        "title": "Orders list",
        "entry_state": "Orders list",
        "entry_route": "/brand-portal/orders",
        "viewport": "desktop",
        "mutates": False,
        "data": [],
        "setting_overrides": {},
        "steps": [
            {
                "step": "Open the orders list",
                "expected_result": "The Payout column shows",
                "step_evidence": "OrdersPage.tsx:12",
                "expected_result_evidence": "OrdersTable.tsx:40",
            }
        ],
        **extra,
    }


def verdict(mode="execute", decision="patch_plan", **extra):
    doc = {
        "schema_version": 2,
        "mode": mode,
        "scenario_id": "orders_list",
        "decision": decision,
        "needs_reseed": decision == "reseed",
        "revised_scenario": None,
        "prior_last_attempt": 2 if mode == "execute" else None,
    }
    doc.update(extra)
    return doc


def plan(*scenarios, **extra):
    return {
        "app": "brand-portal",
        "plan_summary": "Adds a Payout column.",
        "scenarios": list(scenarios),
        **extra,
    }


def seeded(status="created", requirements=None, **status_extra):
    return {
        "seeded_data_status": {
            "status": status,
            "requirements": requirements
            or [{"requirement": "one order", "status": "satisfied"}],
            **status_extra,
        },
        "scenario": {
            "id": "orders_list",
            "setting_overrides": {"payout_column": True},
            "steps": [
                {"step": "Log in as brand@faire.com with password pw"},
                {
                    "step": "Open the orders list",
                    "expected_result": "The Payout column shows",
                },
            ],
        },
        "seeded_data": {"accounts": [{"role": "brand", "email": "brand@faire.com"}]},
    }


class ResolveTestCase(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.work = Path(tmp.name)
        self.files = {}
        self.downloads = []

    def download(self, uri, path):
        self.downloads.append(uri)
        if uri not in self.files:
            raise ValueError(f"downloading {uri} failed")
        path.parent.mkdir(parents=True, exist_ok=True)
        value = self.files[uri]
        path.write_text(value if isinstance(value, str) else json.dumps(value))

    def build(self, context=CONTEXT, platform="web", **options):
        return resolve_scenario.build(
            context,
            "orders_list",
            platform,
            self.download,
            self.work,
            options.get("critique_verdict_uri"),
            options.get("seeded_override_uri"),
            options.get("start_attempt"),
            options.get("allow_internal_retry"),
            options.get("fetch_error"),
        )

    def assertBlocked(self, resolved, reason, blocked_by, needle):
        self.assertEqual("blocked", resolved["status"])
        self.assertEqual(reason, resolved["reason"])
        self.assertEqual(blocked_by, resolved["blocked_by"])
        self.assertIn(needle, resolved["message"])
        self.assertFalse(resolved["retry_allowed"])


class ReadyTests(ResolveTestCase):
    def test_a_scenario_without_data_runs_the_plan_entry(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry())
        resolved = self.build()

        self.assertEqual("ready", resolved["status"])
        self.assertIsNone(resolved["reason"])
        self.assertEqual(entry(), resolved["scenario"])
        self.assertIsNone(resolved["seeded_data"])
        self.assertEqual("brand-portal", resolved["app"])
        self.assertEqual("Adds a Payout column.", resolved["plan_summary"])
        self.assertEqual("PR", resolved["run_type"])
        self.assertEqual(30, resolved["timeout_minutes"])
        self.assertEqual(1, resolved["attempt"])
        self.assertEqual(
            f"{PREFIX}/resources/execute/orders_list/attempt-1/",
            resolved["upload_prefix"],
        )
        self.assertEqual(
            f"{PREFIX}/resources/execute/orders_list/attempt-1/result.json",
            resolved["result_uri"],
        )
        self.assertEqual(
            f"{PREFIX}/resources/execute/orders_list/attempt-1/resolved.json",
            resolved["resolved_uri"],
        )
        self.assertTrue(resolved["retry_allowed"])
        self.assertIsNone(resolved["critique_verdict_uri"])
        self.assertEqual("plan", resolved["scenario_source"])
        self.assertIsNone(resolved["seeded_uri"])
        self.assertEqual([CONTEXT["plan_uri"]], self.downloads)

    def test_the_scenario_app_wins_over_the_plan_app(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry(app="retailer"))
        self.assertEqual("retailer", self.build()["app"])

    def test_retry_is_allowed_only_without_mutation_and_unless_turned_off(self):
        cases = (
            ({"mutates": False}, True, True),
            ({"mutates": True}, True, False),
            ({"mutates": False}, False, False),
            ({}, True, False),
        )
        for fields, allow, expected in cases:
            with self.subTest(fields=fields, allow=allow):
                scenario = {k: v for k, v in entry().items() if k != "mutates"}
                self.files[CONTEXT["plan_uri"]] = plan({**scenario, **fields})
                resolved = self.build(allow_internal_retry=allow)
                self.assertEqual(expected, resolved["retry_allowed"])

    def test_a_start_attempt_override_sets_the_upload_prefix_and_result_uri(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry())
        resolved = self.build(start_attempt=3)

        self.assertEqual(3, resolved["attempt"])
        self.assertTrue(resolved["upload_prefix"].endswith("/attempt-3/"))
        self.assertTrue(resolved["result_uri"].endswith("/attempt-3/result.json"))
        self.assertTrue(resolved["resolved_uri"].endswith("/attempt-3/resolved.json"))


class SeededTests(ResolveTestCase):
    def test_seeded_steps_and_overrides_replace_the_plan_ones(self):
        self.files[CONTEXT["plan_uri"]] = plan(
            entry(data=["one order"], viewport_dimensions={"width": 1280}, country="CA")
        )
        self.files[SEEDED_URI] = seeded()
        resolved = self.build()

        scenario = resolved["scenario"]
        self.assertEqual("ready", resolved["status"])
        self.assertEqual(seeded()["scenario"]["steps"], scenario["steps"])
        self.assertEqual({"payout_column": True}, scenario["setting_overrides"])
        for field in ("entry_state", "entry_route", "viewport", "mutates", "country"):
            self.assertEqual(
                entry()[field] if field != "country" else "CA", scenario[field]
            )
        self.assertEqual({"width": 1280}, scenario["viewport_dimensions"])
        self.assertEqual(seeded()["seeded_data"], resolved["seeded_data"])
        self.assertEqual(SEEDED_URI, resolved["seeded_uri"])

    def test_a_seeded_override_uri_is_the_only_seeded_download(self):
        replay = "s3://bucket/test-artifacts/frontend/old-run/orders_list_seeded_scenario.json"
        self.files[CONTEXT["plan_uri"]] = plan(entry(data=["one order"]))
        self.files[replay] = seeded()
        resolved = self.build(seeded_override_uri=replay)

        self.assertEqual("ready", resolved["status"])
        self.assertEqual(replay, resolved["seeded_uri"])
        self.assertNotIn(SEEDED_URI, self.downloads)

    def test_a_missing_seeded_file_is_a_seed_block(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry(data=["one order"]))
        self.assertBlocked(self.build(), "seed_failed", "data_seeder", "missing")

    def test_a_seeded_file_that_was_not_created_keeps_its_own_block(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry(data=["one order"]))
        self.files[SEEDED_URI] = seeded(
            "blocked", blocked_by="data_seeder", blocked_cause="missing_capability"
        )
        self.assertBlocked(
            self.build(), "missing_capability", "data_seeder", "did not create"
        )

    def test_an_unsatisfied_requirement_is_a_seed_block(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry(data=["one order"]))
        self.files[SEEDED_URI] = seeded(
            requirements=[{"requirement": "a paid order", "status": "unsatisfied"}]
        )
        self.assertBlocked(self.build(), "seed_failed", "data_seeder", "a paid order")


class VerdictTests(ResolveTestCase):
    def setUp(self):
        super().setUp()
        self.files[CONTEXT["plan_uri"]] = plan(entry(data=["one order"]))
        self.files[SEEDED_URI] = seeded()
        self.files[RESEED_URI] = seeded()
        self.files[SEED_RESEED_URI] = seeded()
        self.reviewed(SEEDED_URI)

    def reviewed(self, seeded_uri, critique_verdict_uri=None):
        """The first Execute run the execute verdict reviewed."""
        self.files[REVIEWED_RESULT_URI] = {"resolved_uri": REVIEWED_RESOLVED_URI}
        self.files[REVIEWED_RESOLVED_URI] = {
            "seeded_uri": seeded_uri,
            "critique_verdict_uri": critique_verdict_uri,
        }

    def patched(self, **fields):
        return entry(
            data=["one order"],
            setting_overrides={"payout_column": False},
            steps=[
                {
                    "step": "Open the orders list",
                    "expected_result": "The Payout column shows",
                    "step_evidence": "OrdersPage.tsx:12",
                    "expected_result_evidence": "OrdersTable.tsx:40",
                },
                {
                    "step": "Scroll to the end",
                    "expected_result": "The last order shows its payout",
                    "step_evidence": "OrdersTable.tsx:55",
                    "expected_result_evidence": "OrdersTable.tsx:40",
                },
            ],
            **fields,
        )

    def run_verdict(self, doc, **options):
        self.files[VERDICT_URI] = doc
        return self.build(critique_verdict_uri=VERDICT_URI, **options)

    def test_an_execute_patch_without_reseed_keeps_its_steps_and_the_original_data(
        self,
    ):
        patched = self.patched()
        resolved = self.run_verdict(verdict(revised_scenario=patched))

        self.assertEqual("ready", resolved["status"])
        self.assertEqual(patched, resolved["scenario"])
        self.assertEqual(seeded()["seeded_data"], resolved["seeded_data"])
        self.assertEqual("revised_scenario", resolved["scenario_source"])
        self.assertEqual(SEEDED_URI, resolved["seeded_uri"])
        self.assertEqual(VERDICT_URI, resolved["critique_verdict_uri"])
        self.assertNotIn(RESEED_URI, self.downloads)

    def test_carried_passes_never_change_what_the_rerun_resolves(self):
        patched = self.patched()
        plain = self.run_verdict(verdict(revised_scenario=patched))
        carried = self.run_verdict(
            verdict(
                revised_scenario=patched,
                carried_passes=[
                    {
                        "expected_result": "The Payout column shows",
                        "frame_uri": f"{PREFIX}/resources/critique/orders_list/04.frame.png",
                        "evidence": "The frame at t=3.5s shows the column.",
                    }
                ],
            )
        )

        self.assertEqual(plain, carried)
        self.assertNotIn("carried_passes", json.dumps(carried))

    def test_an_execute_verdict_starts_after_its_prior_last_attempt_with_no_retry(self):
        resolved = self.run_verdict(
            verdict(revised_scenario=self.patched(), prior_last_attempt=2)
        )

        self.assertEqual(3, resolved["attempt"])
        self.assertTrue(resolved["upload_prefix"].endswith("/attempt-3/"))
        self.assertTrue(resolved["result_uri"].endswith("/attempt-3/result.json"))
        self.assertFalse(resolved["retry_allowed"])

    def test_a_reseed_verdict_takes_its_mode_reseed_file_and_its_steps(self):
        cases = {
            "execute reseed": (verdict(decision="reseed"), RESEED_URI),
            "execute patch with needs_reseed": (
                verdict(revised_scenario=self.patched(), needs_reseed=True),
                RESEED_URI,
            ),
            "seed reseed": (verdict(mode="seed", decision="reseed"), SEED_RESEED_URI),
            "seed patch": (
                verdict(mode="seed", revised_scenario=self.patched()),
                SEED_RESEED_URI,
            ),
        }
        for name, (doc, reseed_uri) in cases.items():
            with self.subTest(case=name):
                self.downloads.clear()
                resolved = self.run_verdict(doc)
                scenario = resolved["scenario"]
                other = SEED_RESEED_URI if reseed_uri == RESEED_URI else RESEED_URI
                self.assertEqual("ready", resolved["status"])
                self.assertEqual(reseed_uri, resolved["seeded_uri"])
                self.assertNotIn(SEEDED_URI, self.downloads)
                self.assertNotIn(other, self.downloads)
                self.assertEqual(seeded()["scenario"]["steps"], scenario["steps"])
                self.assertEqual({"payout_column": True}, scenario["setting_overrides"])

    def test_an_execute_patch_after_a_seed_rerun_loads_the_seed_reseed_file(self):
        self.reviewed(SEED_RESEED_URI, SEED_VERDICT_URI)
        patched = self.patched()
        resolved = self.run_verdict(verdict(revised_scenario=patched))

        self.assertEqual("ready", resolved["status"])
        self.assertEqual(SEED_RESEED_URI, resolved["seeded_uri"])
        self.assertEqual(patched, resolved["scenario"])
        self.assertEqual(seeded()["seeded_data"], resolved["seeded_data"])
        self.assertNotIn(SEEDED_URI, self.downloads)
        self.assertNotIn(RESEED_URI, self.downloads)
        self.assertNotIn(SEED_VERDICT_URI, self.downloads)

    def test_an_execute_reseed_keeps_the_seed_patch_the_reviewed_run_used(self):
        seed_patch = self.patched(viewport="mobile")
        self.files[SEED_VERDICT_URI] = verdict(
            mode="seed", revised_scenario=seed_patch, needs_reseed=True
        )
        self.reviewed(SEED_RESEED_URI, SEED_VERDICT_URI)
        resolved = self.run_verdict(verdict(decision="reseed"))

        self.assertEqual("ready", resolved["status"])
        self.assertEqual("revised_scenario", resolved["scenario_source"])
        self.assertEqual("mobile", resolved["scenario"]["viewport"])
        self.assertEqual(RESEED_URI, resolved["seeded_uri"])
        self.assertEqual(seeded()["scenario"]["steps"], resolved["scenario"]["steps"])

    def test_an_inherited_seed_patch_keeps_the_steps_its_seed_rerun_wrote(self):
        self.files[SEED_VERDICT_URI] = verdict(
            mode="seed",
            revised_scenario=self.patched(viewport="mobile"),
            needs_reseed=True,
        )
        self.files[SEED_RESEED_URI] = seeded()
        self.files[SEED_RESEED_URI]["scenario"]["steps"] = [
            "Log in as the seeded retailer"
        ]
        self.reviewed(SEED_RESEED_URI, SEED_VERDICT_URI)
        resolved = self.run_verdict(verdict())

        self.assertEqual("revised_scenario", resolved["scenario_source"])
        self.assertEqual(SEED_RESEED_URI, resolved["seeded_uri"])
        self.assertEqual("mobile", resolved["scenario"]["viewport"])
        self.assertEqual(
            ["Log in as the seeded retailer"], resolved["scenario"]["steps"]
        )
        self.assertNotIn(RESEED_URI, self.downloads)

    def test_an_execute_reseed_after_a_plain_first_run_reseeds_the_plan_entry(self):
        resolved = self.run_verdict(verdict(decision="reseed"))

        self.assertEqual("plan", resolved["scenario_source"])
        self.assertEqual(RESEED_URI, resolved["seeded_uri"])

    def test_a_reviewed_run_that_cannot_be_read_is_a_setup_block(self):
        foreign = "s3://bucket/test-artifacts/frontend/old-run/orders_list_seeded_scenario.json"
        cases = {
            "no result": lambda: self.files.pop(REVIEWED_RESULT_URI),
            "no resolved_uri": lambda: self.files.update(
                {REVIEWED_RESULT_URI: {"resolved_uri": None}}
            ),
            "no resolved": lambda: self.files.pop(REVIEWED_RESOLVED_URI),
            "another run's seeded file": lambda: self.reviewed(foreign),
            "an execute-mode reseed file": lambda: self.reviewed(RESEED_URI),
        }
        for name, break_it in cases.items():
            with self.subTest(case=name):
                self.reviewed(SEEDED_URI)
                break_it()
                resolved = self.run_verdict(verdict(revised_scenario=self.patched()))
                self.assertBlocked(resolved, "setup", "infra", "reviewed")

    def test_a_reviewed_run_driven_by_an_execute_verdict_is_a_setup_block(self):
        self.files[SEED_VERDICT_URI] = verdict(decision="reseed")
        self.reviewed(SEEDED_URI, SEED_VERDICT_URI)
        resolved = self.run_verdict(verdict(decision="reseed"))

        self.assertBlocked(resolved, "setup", "infra", "never critiqued")

    def test_a_seed_verdict_never_reads_a_reviewed_run(self):
        self.run_verdict(verdict(mode="seed", decision="reseed"))
        self.assertFalse([uri for uri in self.downloads if "/execute/" in uri])

    def test_a_seed_verdict_changes_only_the_seed(self):
        resolved = self.run_verdict(verdict(mode="seed", decision="reseed"))

        self.assertEqual(1, resolved["attempt"])
        self.assertTrue(resolved["retry_allowed"])
        self.assertEqual("plan", resolved["scenario_source"])

    def test_a_missing_reseed_file_blocks_and_never_falls_back(self):
        del self.files[RESEED_URI]
        del self.files[SEED_RESEED_URI]
        for doc in (
            verdict(decision="reseed"),
            verdict(mode="seed", decision="reseed"),
        ):
            with self.subTest(mode=doc["mode"]):
                self.downloads.clear()
                resolved = self.run_verdict(doc)
                self.assertBlocked(resolved, "setup", "infra", "never falls back")
                self.assertNotIn(SEEDED_URI, self.downloads)
                self.assertIsNone(resolved["seeded_uri"])

    def test_a_blocked_reseed_file_keeps_its_own_block(self):
        self.files[RESEED_URI] = seeded(
            "blocked", blocked_by="data_seeder", blocked_cause="missing_capability"
        )
        resolved = self.run_verdict(verdict(decision="reseed"))
        self.assertBlocked(
            resolved, "missing_capability", "data_seeder", "did not create"
        )

    def test_a_verdict_that_cannot_drive_a_rerun_is_a_setup_block(self):
        cases = {
            "missing": None,
            "not json": "{",
            "schema 1": verdict(schema_version=1),
            "plan mode": verdict(mode="plan"),
            "other scenario": verdict(scenario_id="other"),
            "accept": verdict(decision="accept"),
            "relabel": verdict(decision="relabel"),
            "revised scenario for another id": verdict(
                revised_scenario=self.patched(id="other")
            ),
        }
        for name, doc in cases.items():
            with self.subTest(case=name):
                self.files.pop(VERDICT_URI, None)
                if doc is not None:
                    self.files[VERDICT_URI] = doc
                resolved = self.build(critique_verdict_uri=VERDICT_URI)
                self.assertBlocked(resolved, "setup", "infra", "Critique verdict")
                self.assertIsNone(resolved["scenario"])

    def test_a_verdict_read_failure_uploads_nothing(self):
        for doc in (None, verdict(prior_last_attempt=None)):
            with self.subTest(verdict=doc):
                self.files.pop(VERDICT_URI, None)
                if doc is not None:
                    self.files[VERDICT_URI] = doc
                resolved = self.build(critique_verdict_uri=VERDICT_URI)
                self.assertEqual("blocked", resolved["status"])
                self.assertIsNone(resolved["upload_prefix"])
                self.assertIsNone(resolved["result_uri"])
                self.assertIsNone(resolved["resolved_uri"])

    def test_overrides_win_over_what_the_verdict_implies(self):
        replay = "s3://bucket/test-artifacts/frontend/old-run/orders_list_seeded_scenario_critique_reseed_execute.json"
        self.files[replay] = seeded()
        resolved = self.run_verdict(
            verdict(decision="reseed"),
            seeded_override_uri=replay,
            start_attempt=5,
            allow_internal_retry=True,
        )

        self.assertEqual("ready", resolved["status"])
        self.assertEqual(replay, resolved["seeded_uri"])
        self.assertEqual(5, resolved["attempt"])
        self.assertTrue(resolved["retry_allowed"])
        self.assertNotIn(RESEED_URI, self.downloads)


class GenericBlockTests(ResolveTestCase):
    def test_a_scenario_missing_from_the_plan_is_blocked(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry(id="other"))
        self.assertBlocked(self.build(), "setup", "infra", "not in test_plan.json")

    def test_an_unreadable_plan_is_blocked(self):
        self.assertBlocked(self.build(), "setup", "infra", "test plan")

    def test_an_unreadable_run_json_is_blocked_without_prefixes(self):
        resolved = self.build(context=None, fetch_error="no credentials")

        self.assertBlocked(resolved, "setup", "infra", "no credentials")
        self.assertIsNone(resolved["upload_prefix"])
        self.assertIsNone(resolved["result_uri"])
        self.assertIsNone(resolved["resolved_uri"])

    def test_web_pr_runs_allow_only_english_locales(self):
        for locale, blocked in (
            ("en", False),
            ("en_US", False),
            ("en_GB", True),
            ("fr", True),
        ):
            with self.subTest(locale=locale):
                self.files[CONTEXT["plan_uri"]] = plan(entry(locale=locale))
                resolved = self.build()
                if blocked:
                    self.assertBlocked(
                        resolved,
                        "missing_localization",
                        "scenario",
                        "missing localization build",
                    )
                else:
                    self.assertEqual("ready", resolved["status"])

    def test_web_feature_runs_skip_the_locale_rule(self):
        self.files[CONTEXT["plan_uri"]] = plan(entry(locale="fr"))
        resolved = self.build(context={**CONTEXT, "run_type": "feature"})
        self.assertEqual("ready", resolved["status"])

    def test_mobile_blocks_any_locale(self):
        for locale in ("en", "fr"):
            with self.subTest(locale=locale):
                self.files[CONTEXT["plan_uri"]] = plan(entry(locale=locale))
                resolved = self.build(platform="mobile")
                self.assertBlocked(
                    resolved, "missing_localization", "scenario", "language"
                )


class MainTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.work = Path(tmp.name)

    def run_main(self, setup_run, *argv):
        with (
            mock.patch.object(
                resolve_scenario, "load_setup_run", return_value=setup_run
            ),
            redirect_stdout(io.StringIO()) as out,
        ):
            code = resolve_scenario.main(
                [
                    "--run-context-uri",
                    f"{PREFIX}/run.json",
                    "--scenario-id",
                    "orders_list",
                    "--platform",
                    "web",
                    "--work-dir",
                    str(self.work),
                    *argv,
                ]
            )
        return code, out.getvalue().strip()

    def fake_setup_run(self, files, fetch_error=None):
        setup_run = mock.Mock()
        setup_run.run_id_from.return_value = "run1"
        run_json = self.work / "run.json"
        run_json.write_text(json.dumps(CONTEXT))
        if fetch_error:
            setup_run.fetch.side_effect = ValueError(fetch_error)
        else:
            setup_run.fetch.return_value = [run_json]

        def download(uri, path):
            if uri not in files:
                raise ValueError(f"downloading {uri} failed")
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(files[uri]))

        setup_run.download.side_effect = download
        return setup_run

    def test_a_first_run_writes_attempt_one(self):
        setup_run = self.fake_setup_run({CONTEXT["plan_uri"]: plan(entry())})
        code, out = self.run_main(setup_run)

        self.assertEqual(0, code)
        self.assertEqual(str(self.work / "attempt-1" / "resolved.json"), out)

    def test_the_critique_verdict_uri_sets_the_attempt(self):
        setup_run = self.fake_setup_run(
            {
                CONTEXT["plan_uri"]: plan(entry()),
                VERDICT_URI: verdict(decision="reseed"),
            }
        )
        _, out = self.run_main(setup_run, "--critique-verdict-uri", VERDICT_URI)

        self.assertEqual(str(self.work / "attempt-3" / "resolved.json"), out)
        resolved = json.loads(Path(out).read_text())
        self.assertEqual(VERDICT_URI, resolved["critique_verdict_uri"])
        self.assertFalse(resolved["retry_allowed"])

    def test_writes_resolved_json_into_the_attempt_dir_and_prints_its_path(self):
        setup_run = self.fake_setup_run({CONTEXT["plan_uri"]: plan(entry())})
        code, out = self.run_main(setup_run, "--start-attempt", "2")

        self.assertEqual(0, code)
        self.assertEqual(str(self.work / "attempt-2" / "resolved.json"), out)
        resolved = json.loads(Path(out).read_text())
        self.assertEqual("ready", resolved["status"])
        self.assertEqual(2, resolved["attempt"])
        self.assertEqual(
            f"{PREFIX}/resources/execute/orders_list/attempt-2/resolved.json",
            resolved["resolved_uri"],
        )

    def test_allow_internal_retry_false_turns_the_retry_off(self):
        setup_run = self.fake_setup_run({CONTEXT["plan_uri"]: plan(entry())})
        _, out = self.run_main(setup_run, "--allow-internal-retry", "false")
        self.assertFalse(json.loads(Path(out).read_text())["retry_allowed"])

    def test_a_failed_run_json_fetch_still_writes_a_blocked_file(self):
        setup_run = self.fake_setup_run({}, fetch_error="no credentials")
        code, out = self.run_main(setup_run)

        self.assertEqual(0, code)
        resolved = json.loads(Path(out).read_text())
        self.assertEqual("blocked", resolved["status"])
        self.assertIn("no credentials", resolved["message"])


if __name__ == "__main__":
    unittest.main()
