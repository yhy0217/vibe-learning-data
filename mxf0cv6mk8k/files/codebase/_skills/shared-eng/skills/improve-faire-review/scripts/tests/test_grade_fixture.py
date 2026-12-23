#!/usr/bin/env python3
"""Tests for grade_fixture.py — CLI, fixture seeding, profile slice, dry-run."""
from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1]
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import grade_fixture  # noqa: E402

_STUB_ORCHESTRATOR = """
name: Code Review Orchestrator
agent_name: code_review_orchestrator
client_type: cursor
author: test@faire.com
input_schema:
  properties:
    repo:
      type: string
    commit_sha:
      type: string
    base_sha:
      type: string
    mode:
      type: string
      default: local
  required: [repo]
defaults:
  model: claude-haiku-5-5
  permission_mode: plan
operations:
  resolve_target_id:
    script: reviews/scripts/resolve_target_id.py
    args:
      commit-sha: "{{ commit_sha | default('') }}"
      base-sha: "{{ base_sha | default('') }}"
    outputs:
      target_id:
        type: string
  leftover_op:
    script: reviews/scripts/noop.py
  prepare_grading_inputs:
    depends_on: [apply_dedup_filter]
    when: "{{ commit_sha is not none or (fetch_pr_metadata.already_reviewed | default(false)) == false }}"
    script: reviews/scripts/prepare_grading_inputs.py
    args:
      surviving-findings: dedup/surviving_findings.json
    outputs:
      findings_to_grade:
        type: array
  grade_finding:
    depends_on: [prepare_grading_inputs]
    prompt: |
      Grade this finding.
      file={{ finding.file_path }}
      Step 2 — verify every material claim
    model: claude-haiku-5-5
    permission_mode: acceptEdits
  merge_grading_verdicts:
    depends_on: [grade_finding]
    script: reviews/scripts/merge_grading_verdicts.py
"""


def _write_stub_shared_eng(root: Path) -> Path:
    pr_ops = root / "faire-agentic-workflows" / "pr-ops"
    scripts = pr_ops / "reviews" / "scripts"
    scripts.mkdir(parents=True)
    yaml_path = pr_ops / "code-review-orchestrator.yaml"
    yaml_path.write_text(_STUB_ORCHESTRATOR)
    (scripts / "resolve_target_id.py").write_text("#!/usr/bin/env python3\n")
    (scripts / "prepare_grading_inputs.py").write_text("#!/usr/bin/env python3\n")
    (scripts / "merge_grading_verdicts.py").write_text("#!/usr/bin/env python3\n")
    subprocess.run(["git", "init"], cwd=root, check=True, capture_output=True)
    subprocess.run(["git", "add", "-A"], cwd=root, check=True, capture_output=True)
    subprocess.run(
        [
            "git",
            "-c",
            "user.name=test",
            "-c",
            "user.email=test@example.com",
            "commit",
            "-m",
            "stub orchestrator",
        ],
        cwd=root,
        check=True,
        capture_output=True,
    )
    return yaml_path


class HelpAndParseTests(unittest.TestCase):
    def test_help_lists_dry_run_and_prompt_ref(self) -> None:
        proc = subprocess.run(
            [sys.executable, str(SCRIPTS / "grade_fixture.py"), "--help"],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("--dry-run", proc.stdout)
        self.assertIn("--prompt-ref", proc.stdout)
        self.assertIn("--runs", proc.stdout)
        self.assertIn("--finding", proc.stdout)
        self.assertIn("--comment-url", proc.stdout)

    def test_parse_prompt_ref_label_and_bare(self) -> None:
        self.assertEqual(grade_fixture.parse_prompt_ref("main"), ("main", "main"))
        self.assertEqual(
            grade_fixture.parse_prompt_ref(
                "new=quinn.cursor.grader-unverified-engine-claims-64b7"
            ),
            ("new", "quinn.cursor.grader-unverified-engine-claims-64b7"),
        )

    def test_finding_from_payload_accepts_text_and_description(self) -> None:
        finding = grade_fixture.finding_from_payload(
            {
                "text": "MySQL cannot join varchar(63) to varchar(32)",
                "file_path": "foo.sqm",
                "line_range": [2, 2],
            },
            source="test",
        )
        self.assertEqual(finding["file_path"], "foo.sqm")
        self.assertEqual(finding["line_range"], [2, 2])
        self.assertIn("cannot join", finding["description"])
        alt = grade_fixture.finding_from_payload(
            {"description": "alt", "path": "bar.sql", "line": 4},
            source="test",
        )
        self.assertEqual(alt["file_path"], "bar.sql")
        self.assertEqual(alt["line_range"], [4, 4])


class ProfileAndSeedTests(unittest.TestCase):
    def test_extract_four_op_profile_rewires_deps_and_drops_other_ops(self) -> None:
        source = __import__("yaml").safe_load(_STUB_ORCHESTRATOR)
        scripts_root = Path("/tmp/pr-ops")
        profile = grade_fixture.extract_four_op_profile(
            source, scripts_root=scripts_root
        )
        self.assertEqual(
            list(profile["operations"]),
            [
                "resolve_target_id",
                "prepare_grading_inputs",
                "grade_finding",
                "merge_grading_verdicts",
            ],
        )
        prep = profile["operations"]["prepare_grading_inputs"]
        self.assertEqual(prep["depends_on"], ["resolve_target_id"])
        self.assertEqual(prep["when"], "{{ commit_sha is not none }}")
        self.assertTrue(Path(prep["script"]).is_absolute())
        self.assertIn("prepare_grading_inputs.py", prep["script"])
        dumped = grade_fixture.dump_profile_yaml(profile)
        self.assertIn("Grade this finding.", dumped)
        self.assertNotIn("leftover_op", dumped)
        self.assertNotIn("cursor_api_key_env_var", profile)

    def test_extract_four_op_profile_keeps_cursor_key_variable(self) -> None:
        source = __import__("yaml").safe_load(_STUB_ORCHESTRATOR)
        source["cursor_api_key_env_var"] = "FAIRE_REVIEW_CURSOR_API_KEY"
        profile = grade_fixture.extract_four_op_profile(
            source, scripts_root=Path("/tmp/pr-ops")
        )
        self.assertEqual(
            profile["cursor_api_key_env_var"], "FAIRE_REVIEW_CURSOR_API_KEY"
        )

    def test_real_orchestrator_profile_has_no_dependency_outside_slice(self) -> None:
        # Use the real orchestrator so a new cross-slice dependency fails here
        # instead of at `faire-agent execute-profile` time.
        shared_eng = grade_fixture.shared_eng_root()
        source = __import__("yaml").safe_load(
            (shared_eng / grade_fixture._ORCHESTRATOR_REL).read_text()
        )
        profile = grade_fixture.extract_four_op_profile(
            source, scripts_root=shared_eng / grade_fixture._ORCHESTRATOR_REL.parent
        )
        operations = profile["operations"]
        for name, op in operations.items():
            deps = [d.rstrip("?") for d in op.get("depends_on") or []]
            with self.subTest(op=name):
                self.assertEqual(
                    [d for d in deps if d not in operations],
                    [],
                    f"{name} depends on an op that is not in the sliced profile",
                )
        # The filter must keep the chain that orders the four ops.
        self.assertEqual(
            operations["prepare_grading_inputs"]["depends_on"], ["resolve_target_id"]
        )
        self.assertIn(
            "prepare_grading_inputs", operations["grade_finding"]["depends_on"]
        )
        self.assertIn(
            "grade_finding", operations["merge_grading_verdicts"]["depends_on"]
        )

    def test_seed_fixture_layout(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            artifact = Path(tmp) / "backend_sha_d1c3f977e830"
            finding = grade_fixture.finding_from_payload(
                {
                    "id": "fixture-1",
                    "text": "join incompatibility",
                    "file_path": "foo.sqm",
                    "line_range": [2, 2],
                },
                source="test",
            )
            grade_fixture.seed_fixture(artifact, finding, pr_diff="diff --git a/foo\n")
            surviving = json.loads(
                (artifact / "dedup" / "surviving_findings.json").read_text()
            )
            self.assertEqual(len(surviving["findings"]), 1)
            self.assertEqual(surviving["findings"][0]["file_path"], "foo.sqm")
            self.assertNotIn("source", surviving["findings"][0])
            filtered = json.loads(
                (artifact / "dedup" / "filtered_findings.json").read_text()
            )
            self.assertEqual(filtered["findings"], [])
            self.assertIn("diff --git", (artifact / "pr.diff").read_text())
            self.assertTrue((artifact / "grading" / "verdicts").is_dir())

    def test_format_table_and_summary(self) -> None:
        rows = [
            {
                "side": "main",
                "run": "1",
                "accept": "true",
                "grader_reason": "widths match convention",
            },
            {
                "side": "new",
                "run": "1",
                "accept": "false",
                "grader_reason": "unverified join/index mechanism",
            },
        ]
        table = grade_fixture.format_table(rows)
        self.assertIn("side", table)
        self.assertIn("grader_reason", table)
        self.assertIn("unverified join/index mechanism", table)
        summary = grade_fixture.summarize_sides(rows)
        self.assertIn("main: accept true=1/1", summary)
        self.assertIn("new: accept true=0/1", summary)


class DryRunTests(unittest.TestCase):
    def test_dry_run_without_anthropic_key(self) -> None:
        env = os.environ.copy()
        env.pop("ANTHROPIC_API_KEY", None)
        with tempfile.TemporaryDirectory() as tmp:
            shared = Path(tmp) / "shared-eng"
            shared.mkdir()
            _write_stub_shared_eng(shared)
            finding_path = Path(tmp) / "finding.json"
            finding_path.write_text(
                json.dumps(
                    {
                        "text": "MySQL cannot join varchar(63) to varchar(32)",
                        "file_path": "foo.sqm",
                        "line_range": [2, 2],
                    }
                )
            )
            proc = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPTS / "grade_fixture.py"),
                    "--repo",
                    "backend",
                    "--commit-sha",
                    "d" * 40,
                    "--base-sha",
                    "a" * 40,
                    "--finding",
                    str(finding_path),
                    "--prompt-ref",
                    "main=HEAD",
                    "--dry-run",
                    "--shared-eng",
                    str(shared),
                    "--runs",
                    "3",
                ],
                capture_output=True,
                text=True,
                check=False,
                env=env,
            )
            self.assertEqual(proc.returncode, 0, proc.stderr)
            payload = json.loads(proc.stdout.split("would run:")[0])
            self.assertEqual(payload["runs"], 3)
            self.assertEqual(payload["prompt_refs"][0]["label"], "main")
            self.assertIn("execute-profile", proc.stdout)
            self.assertNotIn("--client-type cursor", proc.stdout)
            self.assertIn("ANTHROPIC_API_KEY", proc.stderr)
            self.assertIn("unset", proc.stderr)

    def test_eval_without_key_fails(self) -> None:
        env = os.environ.copy()
        env.pop("ANTHROPIC_API_KEY", None)
        with tempfile.TemporaryDirectory() as tmp:
            finding_path = Path(tmp) / "finding.json"
            finding_path.write_text(
                json.dumps(
                    {
                        "text": "x",
                        "file_path": "foo.sqm",
                        "line_range": [2, 2],
                    }
                )
            )
            proc = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPTS / "grade_fixture.py"),
                    "--commit-sha",
                    "d" * 40,
                    "--base-sha",
                    "a" * 40,
                    "--finding",
                    str(finding_path),
                    "--shared-eng",
                    str(tmp),
                ],
                capture_output=True,
                text=True,
                check=False,
                env=env,
            )
        self.assertNotEqual(proc.returncode, 0)
        self.assertIn("ANTHROPIC_API_KEY", proc.stderr)
        self.assertIn("prerequisites failed", proc.stderr)

    def test_read_verdict_from_file(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            artifact = Path(tmp)
            verdicts = artifact / "grading" / "verdicts"
            verdicts.mkdir(parents=True)
            (verdicts / "0.json").write_text(
                json.dumps(
                    {
                        "idx": 0,
                        "accept": False,
                        "grader_reason": "unverified join/index mechanism",
                    }
                )
            )
            accept, reason = grade_fixture.read_verdict(artifact)
            self.assertEqual(accept, "false")
            self.assertIn("unverified", reason)


class CommentUrlTests(unittest.TestCase):
    def test_finding_from_comment_url(self) -> None:
        comment = {
            "path": "backend/foo.sqm",
            "line": 2,
            "body": "🟠 MySQL cannot join varchar widths.\n\n---\nFrom database-migrations",
            "in_reply_to_id": None,
        }
        with (
            patch.object(
                grade_fixture, "_parse_url", return_value=("Faire", "backend", 1, 9)
            ),
            patch.object(grade_fixture, "_gh_json", return_value=comment),
            patch.object(
                grade_fixture, "_resolve_to_finding", return_value=(comment, False)
            ),
        ):
            finding = grade_fixture.finding_from_comment_url(
                "https://github.com/Faire/backend/pull/1#discussion_r9"
            )
        self.assertEqual(finding["file_path"], "backend/foo.sqm")
        self.assertEqual(finding["line_range"], [2, 2])
        self.assertIn("cannot join", finding["description"])
        self.assertNotIn("From database-migrations", finding["description"])


class RunOneTests(unittest.TestCase):
    def test_run_one_uses_profile_client_type(self) -> None:
        with (
            tempfile.TemporaryDirectory() as tmp,
            patch.object(grade_fixture, "seed_fixture"),
            patch.object(grade_fixture, "read_verdict", return_value=("true", "")),
            patch.object(grade_fixture.subprocess, "run") as run,
        ):
            run.return_value.returncode = 0
            profile = Path(tmp) / "profile.yaml"
            profile.write_text("client_type: claude\n")
            grade_fixture.run_one(
                agent=Path("faire-agent"),
                profile=profile,
                working_dir=Path("."),
                artifact=Path("artifact"),
                repo="backend",
                commit_sha="d" * 40,
                base_sha="a" * 40,
                model="claude-haiku-5-5",
                timeout="60",
                finding={},
                pr_diff="",
            )
        argv = run.call_args.args[0]
        self.assertNotIn("--client-type", argv)


if __name__ == "__main__":
    unittest.main()
