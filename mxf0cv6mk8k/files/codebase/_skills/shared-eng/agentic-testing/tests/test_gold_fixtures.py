#!/usr/bin/env python3
import importlib.util
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = Path(__file__).resolve().parent / "fixtures"
SEED = ("data_seeder", "data_incorrect")


def load(name):
    spec = importlib.util.spec_from_file_location(
        name,
        ROOT / "skills" / "agentic-testing-group-failures" / "scripts" / f"{name}.py",
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


failure_groups = load("failure_groups")
score_groups = load("score_groups")


def read(run, name):
    return json.loads((FIXTURES / run / name).read_text())


def groups_file(*clusters):
    return {
        "product_groups": [
            {
                "id": f"g{index}",
                "members": [
                    {"scenario_id": ref.split("#")[0], "check_id": 1} for ref in members
                ],
            }
            for index, members in enumerate(clusters, start=1)
        ]
    }


class GoldFixtureTests(unittest.TestCase):
    def test_gold_labels_every_failed_check_once(self):
        for run, count in (("oct17", 40), ("nov16", 5), ("nov12", 5)):
            with self.subTest(run=run):
                failed = {
                    f"{row['id']}#1"
                    for row in read(run, "test_run.json")["scenarios"]
                    if row["status"] == "failed"
                }
                labelled = [
                    m
                    for group in read(run, "gold.json")["groups"]
                    for m in group["members"]
                ]
                self.assertEqual(count, len(failed))
                self.assertEqual(sorted(failed), sorted(labelled))

    def test_partition_reads_each_fixture(self):
        expected = {
            "oct17": ({(None, None): 17, (None, "timeout"): 2}, 40),
            "nov16": ({SEED: 9, (None, "timeout"): 1}, 5),
            "nov12": ({SEED: 1}, 5),
        }
        for run, (tags, candidates) in expected.items():
            with self.subTest(run=run):
                work = failure_groups.partition(read(run, "test_run.json"), run)
                pairs = {
                    (g["blocked_by"], g["reason"]): g["count"]
                    for g in work["setup_groups"]
                }
                self.assertEqual(tags, pairs)
                self.assertEqual(candidates, len(work["candidates"]))
                self.assertEqual([], work["excluded"])

    def test_baselines_set_the_floor(self):
        expected = {
            "oct17": (29, {"precision": 1.0, "recall": 0.448, "f1": 0.619}),
            "nov16": (5, {"precision": 1.0, "recall": 0.8, "f1": 0.889}),
            "nov12": (4, {"precision": 1.0, "recall": 0.5, "f1": 0.667}),
        }
        for run, (count, singletons) in expected.items():
            with self.subTest(run=run):
                scored = score_groups.gold_clusters(read(run, "gold.json"))
                self.assertEqual(count, len(scored))
                self.assertEqual(
                    singletons, score_groups.baselines(scored)["singletons"]
                )

    def test_nov12_hard_group_accepts_test_011_either_way(self):
        gold = read("nov12", "gold.json")
        core = ["test-016#1", "test-017#1", "test-031#1"]
        for clusters in (
            (core + ["test-011#1"], ["test-028#1"]),
            (core, ["test-011#1"], ["test-028#1"]),
        ):
            with self.subTest(clusters=clusters):
                result = score_groups.score(gold, [groups_file(*clusters)])
                self.assertEqual([], score_groups.failures(result, 0.9))

    def test_nov16_side_remark_merge_is_a_fusion(self):
        gold = read("nov16", "gold.json")
        clusters = (
            ["test-033#1", "test-038#1", "test-004#1"],
            ["test-027#1"],
            ["test-036#1"],
        )
        result = score_groups.score(gold, [groups_file(*clusters)])
        self.assertEqual(["g1 fuses ['G1', 'S-004']"], result["runs"][0]["fused"])


if __name__ == "__main__":
    unittest.main()
