#!/usr/bin/env python3
import copy
import importlib.util
import json
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
from pathlib import Path

SCRIPT = (
    Path(__file__).resolve().parents[1]
    / "skills"
    / "agentic-testing-group-failures"
    / "scripts"
    / "failure_groups.py"
)
SPEC = importlib.util.spec_from_file_location("failure_groups", SCRIPT)
failure_groups = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(failure_groups)

RUN = {
    "scenarios": [
        {
            "id": "test-234",
            "status": "failed",
            "checks": [{"verdict": "pass"}, {"verdict": "fail"}],
        },
        {"id": "test-235", "status": "failed", "checks": [{"verdict": "fail"}]},
        {"id": "test-040", "status": "failed", "checks": [{"verdict": "fail"}]},
        {"id": "test-035", "status": "blocked", "checks": [{"verdict": "blocked"}]},
        {"id": "test-006", "status": "blocked", "checks": [{"verdict": "blocked"}]},
        {"id": "test-001", "status": "passed", "checks": [{"verdict": "pass"}]},
    ]
}

GROUPS = {
    "version": 1,
    "run_id": "run-123",
    "product_groups": [
        {
            "id": "g1",
            "defect": "Lead-time presets from the bulk uploader are missing from the editor list",
            "tier": "signature",
            "count": 2,
            "members": [
                {"scenario_id": "test-234", "check_id": 2},
                {"scenario_id": "test-235", "check_id": 1},
            ],
        },
        {
            "id": "g2",
            "defect": "Saved customization edits return to their old values after reload",
            "tier": "llm",
            "count": 1,
            "members": [{"scenario_id": "test-006", "check_id": None}],
        },
    ],
    "setup_groups": [
        {
            "id": "s1",
            "blocked_by": "data_seeder",
            "reason": "data_incorrect",
            "count": 1,
            "members": [{"scenario_id": "test-035", "check_id": None}],
        }
    ],
    "excluded": [
        {"scenario_id": "test-040", "check_id": 1, "classification": "invalid_check"}
    ],
}


def problems_for(groups, run=RUN):
    problems = failure_groups.file_problems(groups)
    if run is not None:
        problems += failure_groups.coverage_problems(groups, run)
    return problems


class StepRowTests(unittest.TestCase):
    def test_a_failing_result_is_expected_like_a_failing_check(self):
        run = {
            "scenarios": [
                {
                    "id": "new",
                    "status": "failed",
                    "steps": [{"verdict": "pass"}, {"verdict": "fail"}],
                },
                {"id": "old", "status": "failed", "checks": [{"verdict": "fail"}]},
            ]
        }

        self.assertEqual({("new", 2), ("old", 1)}, failure_groups.expected_keys(run))

    def test_a_failing_step_row_becomes_a_candidate_with_its_surface(self):
        run = {
            "scenarios": [
                {
                    "id": "new",
                    "status": "failed",
                    "steps": [
                        {"verdict": "pass"},
                        {
                            "verdict": "fail",
                            "evidence": "No flag",
                            "surface": "/orders",
                        },
                    ],
                }
            ]
        }

        groups = failure_groups.partition(run, "r1")

        self.assertEqual(
            [
                {
                    "scenario_id": "new",
                    "check_id": 2,
                    "classification": "unconfirmed",
                    "notes": "No flag",
                    "surface": "/orders",
                }
            ],
            groups["candidates"],
        )


class FailureGroupsTests(unittest.TestCase):
    def test_valid_file_has_no_problems(self):
        self.assertEqual([], problems_for(GROUPS))

    def test_shape_problems_are_named(self):
        cases = [
            (("product_groups", 0, "count"), 3, "g1: count 3 != 2"),
            (("product_groups", 0, "tier"), "guess", "g1: tier 'guess' is not allowed"),
            (("product_groups", 0, "defect"), "x" * 201, "g1: defect longer than 200"),
            (("product_groups", 1, "id"), "g1", "g1: duplicate id"),
            (
                ("setup_groups", 0, "reason"),
                "seed",
                "s1: blocked_by and reason ('data_seeder', 'seed') are not a pair",
            ),
            (
                ("excluded", 0, "classification"),
                "confirmed_defect",
                "has classification",
            ),
            (("version",), 2, "version 2 is not 1"),
        ]
        for path, value, expected in cases:
            with self.subTest(expected=expected):
                groups = copy.deepcopy(GROUPS)
                target = groups
                for step in path[:-1]:
                    target = target[step]
                target[path[-1]] = value
                problems = problems_for(groups, run=None)
                self.assertTrue(any(expected in p for p in problems), problems)

    def test_group_that_is_not_an_object_is_a_problem(self):
        data = copy.deepcopy(GROUPS)
        data["product_groups"].append("x")
        problems = failure_groups.file_problems(data)
        self.assertIn("product_groups[2]: missing id", problems)

    def test_malformed_members_and_lists_are_problems(self):
        data = copy.deepcopy(GROUPS)
        data["product_groups"][0]["members"] = 5
        data["product_groups"][1]["members"].append(
            {"scenario_id": ["x"], "check_id": 1}
        )
        data["excluded"] = True
        problems = failure_groups.file_problems(data)
        self.assertIn("g1: no members", problems)
        self.assertIn("g2: member without scenario_id", problems)
        self.assertIn("excluded is not a list", problems)
        self.assertFalse([p for p in problems if "appears" in p])

    def test_unrelated_malformed_members_are_not_one_duplicate(self):
        data = copy.deepcopy(GROUPS)
        data["product_groups"][0]["members"] += [{"check_id": 1}, {"check_id": 2}]
        problems = failure_groups.file_problems(data)
        self.assertEqual(2, problems.count("g1: member without scenario_id"))
        self.assertFalse([p for p in problems if "appears" in p])

    def test_setup_member_with_check_id_is_rejected(self):
        groups = copy.deepcopy(GROUPS)
        groups["setup_groups"][0]["members"][0]["check_id"] = 1
        self.assertIn(
            "s1: setup member test-035 check 1 has a check_id",
            problems_for(groups, None),
        )

    def test_member_in_two_places_is_reported(self):
        groups = copy.deepcopy(GROUPS)
        groups["excluded"].append(
            {
                "scenario_id": "test-234",
                "check_id": 2,
                "classification": "fixture_issue",
            }
        )
        self.assertIn("test-234 check 2: appears 2 times", problems_for(groups))

    def test_unplaced_failure_and_unexpected_member_are_reported(self):
        groups = copy.deepcopy(GROUPS)
        groups["product_groups"][0]["members"][0]["check_id"] = 1
        problems = problems_for(groups)
        self.assertIn("test-234 check 2: not placed", problems)
        self.assertIn(
            "test-234 check 1: not a failing check or blocked scenario in test_run.json",
            problems,
        )

    def test_passed_scenario_cannot_be_placed(self):
        groups = copy.deepcopy(GROUPS)
        groups["setup_groups"][0]["members"].append(
            {"scenario_id": "test-001", "check_id": None}
        )
        groups["setup_groups"][0]["count"] = 2
        self.assertIn(
            "test-001: not a failing check or blocked scenario in test_run.json",
            problems_for(groups),
        )

    def test_main_prints_result_and_sets_exit_status(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "test_run.json").write_text(json.dumps(RUN))
            for groups, status in ((GROUPS, 0), ({**GROUPS, "run_id": ""}, 1)):
                with self.subTest(status=status):
                    (root / "failure-groups.json").write_text(json.dumps(groups))
                    output = StringIO()
                    with redirect_stdout(output):
                        result = failure_groups.main(
                            [
                                "validate",
                                str(root / "failure-groups.json"),
                                "--test-run",
                                str(root / "test_run.json"),
                            ]
                        )
                    printed = json.loads(output.getvalue())
                    self.assertEqual(status, result)
                    self.assertEqual(not status, printed["ok"])
                    self.assertEqual(3, printed["groups"])


def failed(sid, *verdicts, reviews=(), observations=None):
    checks = [
        {"verdict": v, "evidence": f"{sid} check {i}"}
        for i, v in enumerate(verdicts, 1)
    ]
    return {
        "id": sid,
        "status": "failed",
        "checks": checks,
        "failure_reviews": list(reviews),
        "observations": observations,
    }


def review(check_id, classification, attempt=1, reason=""):
    return {
        "check_id": check_id,
        "attempt": attempt,
        "classification": classification,
        "reason": reason,
    }


class PartitionLinkTests(unittest.TestCase):
    def test_partition_sorts_blocked_excluded_and_candidates(self):
        run = {
            "scenarios": [
                {
                    "id": "a",
                    "status": "blocked",
                    "message": "fixture_address: none",
                    "blocked_by": "data_seeder",
                    "reason": "data_incorrect",
                },
                {
                    "id": "b",
                    "status": "blocked",
                    "message": "Stopped at the limit",
                    "blocked_by": "infra",
                    "reason": "timeout",
                },
                {
                    "id": "h",
                    "status": "blocked",
                    "message": "Missing localization build for fr-FR",
                    "blocked_by": "scenario",
                    "reason": "missing_localization",
                },
                {"id": "c", "status": "blocked", "message": "Shell stopped"},
                {
                    "id": "i",
                    "status": "blocked",
                    "message": "Seed failed",
                    "blocked_by": "infra",
                    "reason": "seed_failed",
                },
                failed("d", "pass", "fail", reviews=[review(2, "invalid_check")]),
                failed(
                    "e",
                    "fail",
                    reviews=[
                        review(1, "fixture_issue"),
                        review(1, "confirmed_defect", 2, "Saved value reverted"),
                    ],
                    observations="The editor showed the old limit.",
                ),
                failed("f", "fail", "inconclusive"),
                {"id": "g", "status": "passed", "checks": [{"verdict": "pass"}]},
            ]
        }
        work = failure_groups.partition(run, "run-1")
        pairs = {
            (group["blocked_by"], group["reason"]): [
                member["scenario_id"] for member in group["members"]
            ]
            for group in work["setup_groups"]
        }
        expected = {
            (None, None): ["c", "i"],
            (None, "timeout"): ["b"],
            ("data_seeder", "data_incorrect"): ["a"],
            ("scenario", "missing_localization"): ["h"],
        }
        self.assertEqual(expected, pairs)
        self.assertEqual(
            [{"scenario_id": "d", "check_id": 2, "classification": "invalid_check"}],
            work["excluded"],
        )
        candidates = {c["scenario_id"]: c for c in work["candidates"]}
        self.assertEqual(["e", "f"], sorted(candidates))
        self.assertEqual("confirmed_defect", candidates["e"]["classification"])
        self.assertEqual(
            "e check 1\nSaved value reverted\nThe editor showed the old limit.",
            candidates["e"]["notes"],
        )
        self.assertEqual("unconfirmed", candidates["f"]["classification"])
        self.assertNotIn("surface", candidates["e"])

    def test_partition_keeps_the_surface_execute_recorded(self):
        recorded = {
            "w": "/brand-portal/my-shop/products/p_abc12345",
            "m": "Edit product",
            "u": None,
        }
        scenarios = [failed(sid, "fail") for sid in ("w", "m", "u", "n")]
        for scenario in scenarios:
            if scenario["id"] in recorded:
                scenario["checks"][0]["surface"] = recorded[scenario["id"]]
        work = failure_groups.partition({"scenarios": scenarios}, "r")
        surfaces = {
            c["scenario_id"]: c.get("surface", "absent") for c in work["candidates"]
        }
        self.assertEqual({**recorded, "n": "absent"}, surfaces)

    def test_a_check_verify_splits_out_keeps_its_surface(self):
        pages = {"a": "/brand-portal/my-shop/products/p_abc12345", "b": None}
        work = {
            "candidates": [
                {
                    "scenario_id": s,
                    "check_id": 1,
                    "classification": "unconfirmed",
                    "notes": f"{s} note",
                    "surface": page,
                }
                for s, page in pages.items()
            ],
            "signatures": {f"{s}#1": SAVE for s in pages},
        }
        work = failure_groups.apply_signatures(work)
        self.assertEqual([], work["candidates"])
        work = failure_groups.verify({**work, "verdicts": {}})
        surfaces = {
            c["scenario_id"]: c.get("surface", "absent") for c in work["candidates"]
        }
        self.assertEqual(pages, surfaces)

    def link_ids(self, notes, product_groups=()):
        work = {
            "product_groups": list(product_groups),
            "candidates": [
                {"scenario_id": sid, "check_id": cid, "notes": text}
                for sid, cid, text in notes
            ],
        }
        return failure_groups.link(work)

    def test_same_as_references_join_into_one_link_group(self):
        work = self.link_ids(
            [
                (
                    "test-036",
                    1,
                    "Removed choice came back; same non-persistence as test-037.",
                ),
                ("test-037", 1, "Character limit was not kept after reload."),
                (
                    "test-038",
                    1,
                    "Deleted question returned, the same bug as test-037 and test-039.",
                ),
                ("test-039", 2, "Added question was gone."),
                ("test-005", 1, "Required flag reverted."),
            ],
            product_groups=[{"id": "g1"}],
        )
        self.assertEqual(2, len(work["product_groups"]))
        group = work["product_groups"][1]
        self.assertEqual(
            ("g2", "link", None, 4),
            (group["id"], group["tier"], group["defect"], group["count"]),
        )
        self.assertEqual(
            ["test-036", "test-037", "test-038", "test-039"],
            sorted(m["scenario_id"] for m in group["members"]),
        )
        self.assertEqual(["test-005"], [c["scenario_id"] for c in work["candidates"]])

    def test_ambiguous_or_unqualified_references_link_nothing(self):
        work = self.link_ids(
            [
                ("a", 1, "Same error as b."),
                ("b", 1, "First failure."),
                ("b", 2, "Second failure."),
                ("c", 1, "Unlike a, this kept the value."),
                ("d", 1, "Same as d itself."),
            ]
        )
        self.assertEqual([], work["product_groups"])
        self.assertEqual(5, len(work["candidates"]))

    def test_negated_and_run_on_references_link_nothing(self):
        work = self.link_ids(
            [
                ("a", 1, "This is not the same failure as b."),
                ("d", 1, "This isn\u2019t the same failure as b."),
                ("b", 1, "Value same as expected\nc also timed out."),
                ("c", 1, "Its own failure."),
            ]
        )
        self.assertEqual([], work["product_groups"])

    def test_long_negation_prefix_ids_and_shared_notes_link_nothing(self):
        work = self.link_ids(
            [
                ("a", 1, "This does not appear to be the same failure as b."),
                ("d", 1, "This cannot be the same failure as b."),
                ("e", 1, "There is no sign it is the same bug as b."),
                ("x", 1, "Same error as login-guest."),
                ("login", 1, "Its own failure."),
                ("login-guest", 1, "Its own failure."),
                ("c", 1, "Same error as b."),
                ("c", 2, "Same error as b."),
                ("b", 1, "Its own failure."),
            ]
        )
        self.assertEqual(
            [["x", "login-guest"]],
            [[m["scenario_id"] for m in g["members"]] for g in work["product_groups"]],
        )

    def test_candidate_without_a_scenario_id_is_left_alone(self):
        work = self.link_ids(
            [(None, 1, "Same error as b."), ("b", 1, "Same error as test-1.")]
        )
        self.assertEqual([], work["product_groups"])
        self.assertEqual(2, len(work["candidates"]))

    def test_same_links_only_through_as_in_or_like_within_one_clause(self):
        work = self.link_ids(
            [
                ("a", 1, "The same field was empty, unlike c."),
                ("b", 1, "Same page loaded, but c differs."),
                ("d", 1, "This is not the same as a, but same as e."),
                ("e", 1, "Its own failure."),
                ("c", 1, "Its own failure."),
            ]
        )
        self.assertEqual(
            [["d", "e"]],
            [[m["scenario_id"] for m in g["members"]] for g in work["product_groups"]],
        )

    def test_reference_to_a_scenario_with_an_excluded_check_links_nothing(self):
        work = {
            "candidates": [
                {"scenario_id": "a", "check_id": 1, "notes": "Same error as b."},
                {"scenario_id": "b", "check_id": 2, "notes": "Second failure."},
            ],
            "excluded": [
                {"scenario_id": "b", "check_id": 1, "classification": "invalid_check"}
            ],
        }
        self.assertEqual([], failure_groups.link(work)["product_groups"])

    def test_partition_creates_the_out_folder(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "test_run.json").write_text(json.dumps(RUN))
            out = root / "group" / "work.json"
            with redirect_stdout(StringIO()):
                failure_groups.main(
                    [
                        "partition",
                        str(root / "test_run.json"),
                        "--run-id",
                        "r",
                        "--out",
                        str(out),
                    ]
                )
            self.assertTrue(out.is_file())

    def test_partition_and_link_output_validates_once_named(self):
        run = {
            "scenarios": [
                failed(
                    "x",
                    "fail",
                    reviews=[review(1, "confirmed_defect", reason="Same as y.")],
                ),
                failed("y", "fail"),
                {
                    "id": "z",
                    "status": "blocked",
                    "message": "fixture_order: unshipped",
                },
            ]
        }
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "test_run.json").write_text(json.dumps(run))
            work_path = root / "work.json"
            with redirect_stdout(StringIO()):
                failure_groups.main(
                    [
                        "partition",
                        str(root / "test_run.json"),
                        "--run-id",
                        "run-1",
                        "--out",
                        str(work_path),
                    ]
                )
                failure_groups.main(["link", str(work_path)])
            work = json.loads(work_path.read_text())
        self.assertEqual([], work.pop("candidates"))
        work["product_groups"][0]["defect"] = "Saved value reverts after reload"
        self.assertEqual([], problems_for(work, run))


SAVE = {
    "surface": "/brand-portal/my-shop/products/p_p7aantjddf/",
    "action": "Save",
    "entity": "product",
    "field": "Customizations",
    "mismatch": "not_persisted",
}
LEAD = {**SAVE, "action": "import", "field": "lead time", "mismatch": "wrong_value"}


class SignatureTests(unittest.TestCase):
    def test_signature_key_normalises_fields(self):
        expected = (
            "/brand-portal/my-shop/products/:param",
            "save",
            "product",
            "customizations",
            "not_persisted",
        )
        self.assertEqual(expected, failure_groups.signature_key(SAVE))
        templated = {
            **SAVE,
            "surface": "/Brand-Portal/my-shop/products/:productToken?tab=1#x",
        }
        self.assertEqual(expected, failure_groups.signature_key(templated))
        patterned = {
            **SAVE,
            "surface": "/brand-portal/my-shop/products/:productToken([^/]*)",
        }
        self.assertEqual(expected, failure_groups.signature_key(patterned))
        self.assertEqual("lead_time", failure_groups.signature_key(LEAD)[3])

    def test_recorded_path_keys_like_its_route_template(self):
        def key(surface):
            return failure_groups.signature_key({**SAVE, "surface": surface})

        template = "/brand-portal/my-shop/products/:productToken([^/]*)"
        recorded = "/brand-portal/my-shop/products/p_abc12345?tab=1"
        self.assertEqual(key(template), key(recorded))

    def test_only_route_parameter_patterns_lose_their_parentheses(self):
        def surface(value):
            return failure_groups.signature_key({**SAVE, "surface": value})[0]

        self.assertEqual("/orders/:param", surface("/orders/:id((a|b)+)"))
        self.assertNotEqual(surface("Cart (Guest)"), surface("Cart"))

    def test_root_route_and_screen_names_are_valid_surfaces(self):
        self.assertEqual("/", failure_groups.signature_key({**SAVE, "surface": "/"})[0])
        names = ("Product Editor", "product_editor")
        keys = {failure_groups.signature_key({**SAVE, "surface": n})[0] for n in names}
        self.assertEqual({"product_editor"}, keys)

    def test_incomplete_signature_has_no_key(self):
        for signature in ({**SAVE, "mismatch": "broken"}, {**SAVE, "field": " "}, None):
            with self.subTest(signature=signature):
                self.assertIsNone(failure_groups.signature_key(signature))

    def work(self, signatures, candidates, groups=()):
        return {
            "product_groups": [copy.deepcopy(g) for g in groups],
            "candidates": [{"scenario_id": s, "check_id": 1} for s in candidates],
            "signatures": {f"{sid}#1": sig for sid, sig in signatures.items()},
        }

    def test_matching_candidates_form_a_signature_group(self):
        work = self.work(
            {"a": SAVE, "b": SAVE, "c": LEAD, "d": None}, ["a", "b", "c", "d"]
        )
        work = failure_groups.apply_signatures(work)
        self.assertEqual(1, len(work["product_groups"]))
        group = work["product_groups"][0]
        self.assertEqual(
            ("g1", "signature", 2), (group["id"], group["tier"], group["count"])
        )
        self.assertEqual("customizations", group["signature"]["field"])
        self.assertEqual(["c", "d"], [c["scenario_id"] for c in work["candidates"]])
        self.assertEqual(
            ["d"], [c["scenario_id"] for c in failure_groups.unsigned(work)]
        )

    def test_candidates_join_and_merge_link_groups(self):
        link_a = {
            "id": "g1",
            "defect": None,
            "tier": "link",
            "count": 2,
            "members": [
                {"scenario_id": "a", "check_id": 1},
                {"scenario_id": "b", "check_id": 1},
            ],
        }
        link_c = {
            **link_a,
            "id": "g2",
            "members": [{"scenario_id": "c", "check_id": 1}],
        }
        work = self.work(
            {"b": SAVE, "c": SAVE, "e": SAVE, "f": LEAD}, ["e", "f"], [link_a, link_c]
        )
        work = failure_groups.apply_signatures(work)
        self.assertEqual(["g1"], [g["id"] for g in work["product_groups"]])
        group = work["product_groups"][0]
        self.assertEqual(("link", 4), (group["tier"], group["count"]))
        self.assertEqual(
            ["a", "b", "c", "e"], sorted(m["scenario_id"] for m in group["members"])
        )
        self.assertEqual(["f"], [c["scenario_id"] for c in work["candidates"]])

    def test_key_command_reports_unsigned_candidates(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "work.json"
            work = self.work({"a": SAVE, "b": SAVE}, ["a", "b", "c"])
            path.write_text(json.dumps({**work, "setup_groups": [], "excluded": []}))
            output = StringIO()
            with redirect_stdout(output):
                failure_groups.main(["key", str(path)])
            summary = json.loads(output.getvalue())
            saved = json.loads(path.read_text())
        self.assertEqual(
            (1, 1, 1),
            (summary["product_groups"], summary["candidates"], summary["unsigned"]),
        )
        self.assertEqual("signature", saved["product_groups"][0]["tier"])


def candidates(*scenario_ids):
    return [{"scenario_id": sid, "check_id": 1} for sid in scenario_ids]


class BucketAgreeTests(unittest.TestCase):
    def test_buckets_put_similar_checks_together_with_three_stable_orders(self):
        ids = [f"t{n:02d}" for n in range(23)]
        signatures = {"t05#1": SAVE, "t17#1": SAVE, "t09#1": LEAD}
        work = {
            "run_id": "run-1",
            "candidates": candidates(*ids),
            "signatures": signatures,
        }
        buckets = failure_groups.make_buckets(copy.deepcopy(work))["buckets"]
        self.assertEqual([10, 10, 3], [len(b["members"]) for b in buckets])
        self.assertEqual(["t09#1", "t05#1", "t17#1"], buckets[0]["members"][:3])
        for bucket in buckets:
            self.assertEqual(3, len(bucket["orders"]))
            self.assertEqual(bucket["members"], bucket["orders"][0])
            for order in bucket["orders"]:
                self.assertEqual(sorted(bucket["members"]), sorted(order))
        self.assertNotEqual(buckets[0]["orders"][0], buckets[0]["orders"][1])
        self.assertEqual(
            buckets, failure_groups.make_buckets(copy.deepcopy(work))["buckets"]
        )

    def test_pairs_need_two_of_three_proposals(self):
        members = ["a", "b", "c", "d"]
        partitions = [
            [{"members": ["a", "b", "d"]}, {"members": ["c"]}],
            [{"members": ["a", "b"]}, {"members": ["c", "d"]}],
            [{"members": ["b", "c"]}, {"members": ["a"]}, {"members": ["d"]}],
        ]
        clusters = failure_groups.agreed_clusters(members, partitions)
        self.assertEqual([["a", "b"]], [sorted(c) for c in clusters])
        partitions[2] = [{"members": ["b", "c", "d"]}, {"members": ["a"]}]
        clusters = failure_groups.agreed_clusters(members, partitions)
        self.assertEqual([["a", "b", "c", "d"]], [sorted(c) for c in clusters])

    def test_overlapping_groups_in_one_proposal_count_once(self):
        overlapping = [{"members": ["a", "b"]}, {"members": ["a", "b", "c"]}]
        apart = [{"members": ["a"]}, {"members": ["b"]}, {"members": ["c"]}]
        clusters = failure_groups.agreed_clusters(
            ["a", "b", "c"], [overlapping, apart, apart]
        )
        self.assertEqual([], clusters)

    def test_malformed_proposals_are_skipped(self):
        partitions = [
            None,
            [["a#1"], {"members": ["a#1", ["b#1"], "b#1"]}],
            [{"defect": "Edits revert", "members": ["a#1", "b#1", {}]}],
        ]
        clusters = failure_groups.agreed_clusters(["a#1", "b#1"], partitions)
        self.assertEqual([["a#1", "b#1"]], [sorted(c) for c in clusters])
        self.assertEqual(
            "Edits revert", failure_groups.best_defect(["a#1", "b#1"], partitions)
        )

    def test_unusable_proposed_names_are_skipped(self):
        partitions = [
            [{"defect": "x" * 201, "members": ["a", "b"]}],
            [{"defect": ["not a string"], "members": ["a", "b"]}],
            [{"defect": "Saved limit reverts", "members": ["a"]}],
        ]
        self.assertEqual(
            "Saved limit reverts", failure_groups.best_defect(["a", "b"], partitions)
        )

    def test_bucket_size_below_one_is_rejected(self):
        with self.assertRaises(SystemExit), redirect_stderr(StringIO()):
            failure_groups.main(["bucket", "work.json", "--size", "0"])

    def test_agree_names_groups_and_keeps_the_rest_as_candidates(self):
        work = {
            "product_groups": [{"id": "g4", "members": []}],
            "candidates": candidates("a", "b", "c", "x", "y"),
            "buckets": [
                {"id": "b1", "members": ["a#1", "b#1", "c#1"]},
                {"id": "b2", "members": ["x#1", "y#1"]},
            ],
            "proposals": {
                "b1": [
                    [
                        {
                            "defect": "Edits revert after reload",
                            "members": ["a#1", "b#1"],
                        }
                    ],
                    [
                        {"defect": "Short", "members": ["a#1"]},
                        {"defect": "Other", "members": ["b#1", "c#1"]},
                    ],
                    [
                        {
                            "defect": "Edits are not saved",
                            "members": ["a#1", "b#1", "c#1"],
                        }
                    ],
                ],
                "b2": [[{"defect": "Same", "members": ["x#1", "y#1"]}]],
            },
        }
        work = failure_groups.agree(work)
        new = work["product_groups"][1]
        self.assertEqual(("g5", "llm", 3), (new["id"], new["tier"], new["count"]))
        self.assertEqual("Edits are not saved", new["defect"])
        self.assertEqual(["x", "y"], [c["scenario_id"] for c in work["candidates"]])

    def test_bucket_command_honours_size(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "work.json"
            path.write_text(
                json.dumps(
                    {
                        "run_id": "run-1",
                        "product_groups": [],
                        "setup_groups": [],
                        "excluded": [],
                        "candidates": candidates("a", "b", "c"),
                    }
                )
            )
            output = StringIO()
            with redirect_stdout(output):
                failure_groups.main(["bucket", str(path), "--size", "2"])
        self.assertEqual(2, json.loads(output.getvalue())["buckets"])


def group(gid, *scenario_ids, defect=None, tier="llm"):
    members = candidates(*scenario_ids)
    return {
        "id": gid,
        "defect": defect,
        "tier": tier,
        "count": len(members),
        "members": members,
    }


class AssignVerifyWriteTests(unittest.TestCase):
    def test_assign_needs_both_orders_to_pick_the_same_group(self):
        work = {
            "product_groups": [group("g1", "a")],
            "candidates": candidates("b", "c", "d", "e", "f"),
            "assignments": {
                "b#1": ["g1", "g1"],
                "c#1": ["g1", None],
                "d#1": [None, None],
                "e#1": ["g9", "g9"],
                "f#1": [["g1"], ["g1"]],
            },
        }
        work = failure_groups.assign(work)
        self.assertEqual(
            ["a", "b"], [m["scenario_id"] for m in work["product_groups"][0]["members"]]
        )
        self.assertEqual(2, work["product_groups"][0]["count"])
        self.assertEqual(
            ["c", "d", "e", "f"], [c["scenario_id"] for c in work["candidates"]]
        )

    def test_verify_splits_out_members_without_two_keeps(self):
        work = {
            "product_groups": [group("g1", "a", "b", "c", "d"), group("g2", "x", "y")],
            "candidates": candidates("z"),
            "verdicts": {
                "g1": {
                    "a#1": ["keep", "keep"],
                    "b#1": ["keep", "split"],
                    "d#1": ["keep", "keep"],
                },
                "g2": {"x#1": ["keep", "keep"], "y#1": ["split", "split"]},
            },
        }
        work = failure_groups.verify(work)
        self.assertEqual(["g1"], [g["id"] for g in work["product_groups"]])
        kept = work["product_groups"][0]
        self.assertEqual(
            (["a", "d"], 2),
            ([m["scenario_id"] for m in kept["members"]], kept["count"]),
        )
        self.assertEqual(
            ["z", "b", "c", "y", "x"], [c["scenario_id"] for c in work["candidates"]]
        )

    def test_split_out_members_keep_their_notes_and_bad_verdicts_split(self):
        work = {
            "candidates": [
                {
                    "scenario_id": s,
                    "check_id": 1,
                    "classification": "unconfirmed",
                    "notes": f"{s} note",
                }
                for s in ("a", "b")
            ],
            "signatures": {f"{s}#1": SAVE for s in ("a", "b")},
        }
        work = failure_groups.apply_signatures(work)
        work["product_groups"].append(group("g9", "c", "d"))
        work["verdicts"] = {"g1": {"a#1": ["keep", "keep"]}, "g9": "keep"}
        work = failure_groups.verify(work)
        self.assertEqual([], work["product_groups"])
        returned = {c["scenario_id"]: c.get("notes") for c in work["candidates"]}
        self.assertEqual({"a": "a note", "b": "b note", "c": None, "d": None}, returned)

    def test_write_names_groups_adds_singles_and_validates(self):
        run = {"scenarios": [failed(sid, "fail") for sid in ("a", "b", "c")]}
        work = {
            "run_id": "run-1",
            "product_groups": [{**group("g2", "a", "b"), "signature": SAVE}],
            "setup_groups": [],
            "excluded": [],
            "candidates": [
                {"scenario_id": "c", "check_id": 1, "notes": "Limit not kept"}
            ],
            "buckets": [],
            "defects": {
                "g2": "Saved customizations revert after reload",
                "c#1": "Character limit is not kept",
            },
        }
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "work.json").write_text(json.dumps(work))
            (root / "test_run.json").write_text(json.dumps(run))
            args = ["write", str(root / "work.json"), "--out", str(root / "fg.json")]
            args += ["--test-run", str(root / "test_run.json")]
            with redirect_stdout(StringIO()):
                status = failure_groups.main(args)
            written = json.loads((root / "fg.json").read_text())
            work["defects"].pop("c#1")
            (root / "work.json").write_text(json.dumps(work))
            output = StringIO()
            with redirect_stdout(output):
                missing = failure_groups.main(args)
        self.assertEqual(0, status)
        self.assertEqual(
            ["version", "run_id", "product_groups", "setup_groups", "excluded"],
            list(written),
        )
        single = written["product_groups"][1]
        self.assertEqual(
            ("g3", "single", "Character limit is not kept"),
            (single["id"], single["tier"], single["defect"]),
        )
        self.assertEqual(SAVE, written["product_groups"][0]["signature"])
        self.assertEqual(1, missing)
        self.assertIn("g3: missing defect", json.loads(output.getvalue())["problems"])


class SmallBucketAndSortTests(unittest.TestCase):
    def test_unsigned_checks_sort_by_the_fields_they_have(self):
        ids = [f"t{n:02d}" for n in range(12)]
        blank = {**SAVE, "surface": ""}
        work = {
            "run_id": "run-1",
            "candidates": candidates(*ids),
            "signatures": {"t01#1": blank, "t11#1": blank},
        }
        buckets = failure_groups.make_buckets(work)["buckets"]
        self.assertIn("t01#1", buckets[0]["members"])
        self.assertIn("t11#1", buckets[0]["members"])

    def test_unsigned_checks_missing_only_a_page_sort_next_to_near_matches(self):
        ids = [f"t{n:02d}" for n in range(12)]
        signatures = {
            f"t{n:02d}#1": {**LEAD, "mismatch": "broken"} for n in range(1, 8)
        }
        signatures["t00#1"] = {**SAVE, "surface": ""}
        signatures["t11#1"] = {**SAVE, "surface": "/orders/o_abc123"}
        work = {
            "run_id": "run-1",
            "candidates": candidates(*ids),
            "signatures": signatures,
        }
        buckets = failure_groups.make_buckets(work)["buckets"]
        first = buckets[0]["members"]
        self.assertEqual(first.index("t00#1") + 1, first.index("t11#1"))

    def test_small_buckets_get_one_order_and_one_result_is_enough(self):
        work = {"run_id": "run-1", "candidates": candidates("a", "b")}
        work = failure_groups.make_buckets(work)
        self.assertEqual([["a#1", "b#1"]], work["buckets"][0]["orders"])
        work["proposals"] = {
            "b1": [[{"defect": "Filters modal is empty", "members": ["a#1", "b#1"]}]]
        }
        work = failure_groups.agree(work)
        self.assertEqual(["llm"], [g["tier"] for g in work["product_groups"]])
        self.assertEqual([], work["candidates"])

    def test_one_pick_is_enough_only_with_one_product_group(self):
        lone = failure_groups.assign(
            {
                "product_groups": [group("g1", "a")],
                "candidates": candidates("b"),
                "assignments": {"b#1": ["g1"]},
            }
        )
        self.assertEqual(2, lone["product_groups"][0]["count"])
        two = failure_groups.assign(
            {
                "product_groups": [group("g1", "a"), group("g2", "x")],
                "candidates": candidates("b"),
                "assignments": {"b#1": ["g1"]},
            }
        )
        self.assertEqual(["b"], [c["scenario_id"] for c in two["candidates"]])

    def test_one_keep_is_enough_only_in_a_group_of_two(self):
        work = failure_groups.verify(
            {
                "product_groups": [group("g1", "a", "b"), group("g2", "x", "y", "z")],
                "candidates": [],
                "verdicts": {
                    "g1": {"a#1": ["keep"], "b#1": ["keep"]},
                    "g2": {
                        "x#1": ["keep"],
                        "y#1": ["keep", "keep"],
                        "z#1": ["keep", "keep"],
                    },
                },
            }
        )
        self.assertEqual(
            [["a", "b"], ["y", "z"]],
            [[m["scenario_id"] for m in g["members"]] for g in work["product_groups"]],
        )
        self.assertEqual(["x"], [c["scenario_id"] for c in work["candidates"]])


if __name__ == "__main__":
    unittest.main()
