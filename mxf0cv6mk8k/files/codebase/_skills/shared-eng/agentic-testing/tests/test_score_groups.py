#!/usr/bin/env python3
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
    / "score_groups.py"
)
SPEC = importlib.util.spec_from_file_location("score_groups", SCRIPT)
score_groups = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(score_groups)

GOLD = {
    "groups": [
        {"id": "G1", "tier": "hard", "members": ["a#1", "b#1"], "optional": ["d#None"]},
        {"id": "G2", "tier": "high", "members": ["c#1"]},
        {"id": "G7", "tier": "low", "members": ["e#1", "f#1"]},
    ]
}


def predicted(*groups):
    return {
        "product_groups": [
            {
                "id": f"g{index}",
                "members": [
                    {"scenario_id": item.split("#")[0], "check_id": item.split("#")[1]}
                    for item in members
                ],
            }
            for index, members in enumerate(groups, start=1)
        ]
    }


class ScoreGroupsTests(unittest.TestCase):
    def test_bcubed_matches_hand_computed_values(self):
        gold = {"a#1": "G1", "b#1": "G1", "c#1": "G2"}
        merged = {"a#1": "x", "b#1": "x", "c#1": "x"}
        self.assertEqual(
            {"precision": 0.556, "recall": 1.0, "f1": 0.714},
            score_groups.bcubed(merged, gold),
        )
        self.assertEqual(
            {"precision": 1.0, "recall": 0.667, "f1": 0.8},
            score_groups.baselines(gold)["singletons"],
        )

    def test_low_groups_are_left_out_of_the_scores(self):
        self.assertEqual(
            {"a#1": "G1", "b#1": "G1", "c#1": "G2"}, score_groups.gold_clusters(GOLD)
        )

    def test_hard_check_allows_optional_members_only(self):
        cases = [
            (predicted(["a#1", "b#1", "d#None"]), True, ""),
            (predicted(["a#1"], ["b#1"]), False, "split across"),
            (predicted(["a#1", "b#1", "e#1"]), False, "g1 also holds ['e#1']"),
        ]
        for groups_file, passed, problem in cases:
            with self.subTest(problem=problem):
                clusters = score_groups.predicted_clusters(groups_file)
                [check] = score_groups.hard_checks(clusters, GOLD)
                self.assertEqual(passed, check["passed"])
                self.assertTrue(all(problem in p for p in check["problems"]))

    def test_fused_names_groups_that_join_gold_groups(self):
        clusters = score_groups.predicted_clusters(predicted(["a#1", "c#1"], ["b#1"]))
        gold = score_groups.gold_clusters(GOLD)
        self.assertEqual(["g1 fuses ['G1', 'G2']"], score_groups.fused(clusters, gold))

    def test_pair_flip_rate_counts_changed_pairs(self):
        items = {"a#1": "G1", "b#1": "G1", "c#1": "G2"}
        first = score_groups.predicted_clusters(predicted(["a#1", "b#1"]))
        second = score_groups.predicted_clusters(predicted(["a#1"], ["b#1", "c#1"]))
        self.assertEqual(0.667, score_groups.stability([first, second], items))
        self.assertIsNone(score_groups.stability([first], items))

    def test_min_precision_gate_sets_the_exit_status(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "gold.json").write_text(json.dumps(GOLD))
            (root / "good.json").write_text(
                json.dumps(predicted(["a#1", "b#1"], ["c#1"]))
            )
            (root / "bad.json").write_text(json.dumps(predicted(["a#1", "b#1", "c#1"])))
            results = {}
            for name in ("good", "bad"):
                output = StringIO()
                with redirect_stdout(output):
                    status = score_groups.main(
                        [
                            str(root / "gold.json"),
                            str(root / f"{name}.json"),
                            "--min-precision",
                            "0.9",
                        ]
                    )
                results[name] = (status, json.loads(output.getvalue()))
        self.assertEqual(0, results["good"][0])
        self.assertEqual(
            {"precision": 1.0, "recall": 1.0, "f1": 1.0},
            results["good"][1]["runs"][0]["bcubed"],
        )
        status, printed = results["bad"]
        self.assertEqual(1, status)
        self.assertIn("run 1: g1 fuses ['G1', 'G2']", printed["problems"])

    def test_bad_input_exits_2(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "gold.json").write_text(json.dumps(GOLD))
            (root / "renamed.json").write_text(json.dumps({"groups": []}))
            (root / "broken.json").write_text("{")
            (root / "good.json").write_text(json.dumps(predicted(["a#1"])))
            (root / "nogroups.json").write_text(json.dumps({"group": []}))
            (root / "list.json").write_text("[]")
            (root / "noid.json").write_text(
                json.dumps({"groups": [{"tier": "high", "members": ["a#1"]}]})
            )
            cases = [("gold", n) for n in ("renamed", "broken", "missing")]
            (root / "badmember.json").write_text(
                json.dumps(
                    {"groups": [{"id": "G1", "tier": "high", "members": [["a#1"]]}]}
                )
            )
            (root / "badoptional.json").write_text(
                json.dumps(
                    {
                        "groups": [
                            {
                                "id": "G1",
                                "tier": "hard",
                                "members": ["a#1"],
                                "optional": [1],
                            }
                        ]
                    }
                )
            )
            (root / "badtier.json").write_text(
                json.dumps(
                    {
                        "groups": [
                            {"id": "G1", "tier": "high", "members": ["a#1"]},
                            {"id": "G2", "tier": "hgih", "members": ["b#1"]},
                        ]
                    }
                )
            )
            (root / "dupgold.json").write_text(
                json.dumps(
                    {
                        "groups": [
                            {"id": "G1", "tier": "high", "members": ["a#1"]},
                            {"id": "G2", "tier": "hard", "members": ["a#1", "b#1"]},
                        ]
                    }
                )
            )
            cases += [
                (n, "good")
                for n in (
                    "nogroups",
                    "list",
                    "noid",
                    "badmember",
                    "badoptional",
                    "badtier",
                    "dupgold",
                )
            ]
            for gold, groups in cases:
                with self.subTest(gold=gold, groups=groups), redirect_stderr(
                    StringIO()
                ):
                    status = score_groups.main(
                        [str(root / f"{gold}.json"), str(root / f"{groups}.json")]
                    )
                    self.assertEqual(2, status)

    def test_gate_fails_a_file_that_leaves_scored_members_out(self):
        result = score_groups.score(GOLD, [predicted(["a#1", "b#1"])])
        self.assertEqual(["c#1"], result["runs"][0]["missing"])
        self.assertEqual(1.0, result["runs"][0]["bcubed"]["precision"])
        self.assertEqual(["run 1: missing ['c#1']"], score_groups.failures(result, 0.9))

    def test_repeated_or_malformed_groups_are_rejected(self):
        for groups_file in (
            predicted(["a#1", "b#1"], ["b#1"]),
            {"product_groups": [{"id": "g1", "members": []}] * 2},
            {"product_groups": [{"id": ["g1"], "members": []}]},
        ):
            with self.subTest(groups_file=groups_file):
                with self.assertRaises(score_groups.InputError):
                    score_groups.predicted_clusters(groups_file)

    def test_gate_uses_unrounded_precision(self):
        result = {
            "runs": [
                {
                    "bcubed": {"precision": 0.9},
                    "exact_precision": 0.8996,
                    "hard_checks": [],
                    "fused": [],
                }
            ]
        }
        self.assertEqual(
            ["run 1: precision 0.8996 < 0.9"], score_groups.failures(result, 0.9)
        )


if __name__ == "__main__":
    unittest.main()
