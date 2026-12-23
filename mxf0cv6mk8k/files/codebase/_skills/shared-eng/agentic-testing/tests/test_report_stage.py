#!/usr/bin/env python3
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REPORT = ROOT / "skills" / "agentic-testing-report"
FEEDBACK = ROOT / "skills" / "agentic-testing-run-feedback" / "SKILL.md"


def squashed(path):
    return re.sub(r"\s+", " ", path.read_text())


class ReportSkillTest(unittest.TestCase):
    def test_it_loads_a_reference_by_run_type(self):
        text = squashed(REPORT / "SKILL.md")
        self.assertIn("Read `run_type` from `run.json`", text)
        for name in ("pr.md", "feature.md"):
            self.assertIn(f"references/{name}", text)
            self.assertTrue((REPORT / "references" / name).is_file())
        self.assertIn("a `run_type` this table does not list", text)

    def test_the_shared_skill_holds_no_pr_comment_steps(self):
        text = squashed(REPORT / "SKILL.md")
        self.assertNotIn("render_comment.py", text)
        self.assertNotIn("--comment", text)
        self.assertNotIn("PR_HEAD_SHA", text)

    def test_pr_reference_keeps_the_comment_rules(self):
        text = squashed(REPORT / "references" / "pr.md")
        self.assertIn("require `PR_HEAD_SHA == source_sha`", text)
        self.assertIn("render_comment.py", text)
        self.assertIn("check_report.py", text)
        self.assertIn("--comment", text)
        self.assertIn("Never write the comment yourself", text)
        self.assertIn("In benchmark mode, return the body without posting", text)


class FeatureReportReferenceTest(unittest.TestCase):
    def setUp(self):
        self.text = squashed(REPORT / "references" / "feature.md")

    def test_no_pull_request_comment_and_no_linear_write(self):
        self.assertIn("No pull request comment", self.text)
        self.assertIn("`comment_body` is `null`", self.text)
        self.assertIn("Linear is never written to", self.text)
        self.assertNotRegex(self.text, r"\bsave_(issue|comment|project)\b")

    def test_the_test_doc_reads_step_rows_and_old_check_rows(self):
        self.assertIn("`Expected result: <text>`", self.text)
        self.assertIn(
            "For a run row with `steps` rows, write each row's `expected_result`",
            self.text,
        )
        self.assertIn("An older row with `checks` is written as before", self.text)

    def test_only_data_seeder_and_the_notion_test_doc_are_written(self):
        self.assertIn("Never commit to `Faire/frontend`", self.text)
        self.assertIn(
            "The one repository this stage writes to is `Faire/data-seeder`", self.text
        )
        self.assertIn("The one Notion write is the test doc", self.text)
        self.assertIn("never use a draft", self.text)

    def test_the_data_seeder_pull_request_follows_the_v2_contract(self):
        for needle in (
            "exactly `failed`",
            "`create_pr: false`",
            "`persistence: permanent`",
            "e2e-seed/<subject>",
            "data/prerelease/e2e/<subject>/<scenario_id>/",
            "[E2E seed] <feature_name> failed-test data (DO NOT MERGE)",
            "`run-ci` and `DO NOT MERGE`",
            "data-seeder-pull-requests.json",
            "is **never merged**",
        ):
            self.assertIn(needle, self.text)

    def test_owners_come_from_research_json(self):
        self.assertIn("`owners[]` entry of `$PLAN_DIR/research.json`", self.text)
        self.assertIn("each DRI first", self.text)

    def test_a_failure_in_a_sink_never_fails_the_run(self):
        self.assertIn(
            "never fails because a Notion, data-seeder, or Slack step failed", self.text
        )

    def test_credentials_are_never_copied(self):
        self.assertIn("Never put a password, token, cookie", self.text)

    def test_return_names_the_feature_fields(self):
        skill = squashed(REPORT / "SKILL.md")
        for field in (
            "notion_doc_url",
            "data_seeder_pr_url",
            "feature_notes",
            "owners",
        ):
            self.assertIn(field, skill)
            self.assertIn(f"`{field}`", self.text)


class FeatureSlackMessageTest(unittest.TestCase):
    def test_a_feature_run_posts_in_testing_party_bot(self):
        text = squashed(FEEDBACK)
        self.assertIn("`#testing-party-bot`", text)
        self.assertIn("| Feature runs (any repository) | `C0CBWQ5KN8Y`", text)
        self.assertIn(
            "whatever its repository, never in a repository's progress channel", text
        )
        self.assertIn('the "repository not in the table" rule never silences it', text)
        self.assertIn("**Report**, for a `feature` run", text)
        for field in (
            "notion_doc_url",
            "data_seeder_pr_url",
            "feature_notes",
            "owners",
        ):
            self.assertIn(f"`{field}`", text)
        self.assertIn("(DO NOT MERGE)", text)

    def test_the_feature_row_is_not_mistaken_for_a_repository(self):
        table = FEEDBACK.read_text().split("\n## Channels\n", 1)[1].split("\n## ", 1)[0]
        rows = re.findall(r"^\| ([^|]+?)\s*\| `(C[A-Z0-9]+)`", table, re.MULTILINE)
        repositories = [name for name, _ in rows if name.startswith("`Faire/")]
        self.assertEqual(3, len(repositories))
        self.assertIn(("Feature runs (any repository)", "C0CBWQ5KN8Y"), rows)
        self.assertEqual(4, len(rows))


if __name__ == "__main__":
    unittest.main()
