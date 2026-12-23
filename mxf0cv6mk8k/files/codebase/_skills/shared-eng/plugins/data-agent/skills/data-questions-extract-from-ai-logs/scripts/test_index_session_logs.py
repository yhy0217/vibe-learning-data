#!/usr/bin/env python3
"""Tests for data-agent-ask scoping and secret redaction across index, push, and render."""

from __future__ import annotations

import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))
import index_session_logs as idx  # noqa: E402
import push_to_snowflake as push  # noqa: E402
import render_report as render  # noqa: E402

# Built from fragments so secret scanners do not flag this file.
FAKE_KEY = "sk" + "-" + "FAKE" * 6
SQL_CALL = {
    "type": "tool_use",
    "name": "Shell",
    "input": {"command": "python3 snowflake_query.py 'select 1'"},
}
ASK_READ = {
    "type": "tool_use",
    "name": "Read",
    "input": {"path": "/repo/.claude/skills/data-agent-ask/SKILL.md"},
}

# Shape of build_eval_prompt() in Faire/data-agent
# src/data_agent/eval/eval_harness/eval_prompt.py.
_OUTPUT_CONTRACT = (
    "END your response with this fenced JSON block. It is required — emit it even "
    "when the prose answer is complete, and emit nothing after it:\n"
    '```json\n{\n  "decision": "Answer|Clarify|Decline",\n  "error": null\n}\n```'
)
CURRENT_EVAL_PROMPT = (
    "Run the /data-agent-ask skill with the user question below and respond with the "
    "full response, including the results, SQL, and supporting detail.\n\n"
    "RESPONSE_FORMAT: production\n\n"
    "CONTEXT_LEVEL: all\n"
    "At this level you may read: READMEs (company → pillar → pod) plus mapped `_knowledge/`.\n"
    "Do not hand off to workflows under eval (`workflows/`). Stay in the ask skill so "
    "the harness can score the answer.\n\n"
    "FORBIDDEN: evals/, experiments/, src/, scripts/, and any file naming this task id "
    "(ads_spend_001). Do not look up the expected answer.\n"
    "Write SQL with live lowercase schema.table names.\n\n"
    "QUESTION: What was ads spend last week?\n\n" + _OUTPUT_CONTRACT
)
CUSTOM_PREAMBLE_EVAL_PROMPT = (
    "Answer using the ads context pack only.\n\n"
    "QUESTION: What was ads spend last week?\n\n" + _OUTPUT_CONTRACT
)


def cursor_user(text: str) -> dict[str, Any]:
    return {
        "role": "user",
        "message": {
            "content": [
                {"type": "text", "text": f"<user_query>\n{text}\n</user_query>"}
            ]
        },
    }


def cursor_tools(*blocks: dict[str, Any]) -> dict[str, Any]:
    return {"role": "assistant", "message": {"content": list(blocks)}}


def claude_user(content: Any, **extra: Any) -> dict[str, Any]:
    return {"type": "user", "message": {"role": "user", "content": content}, **extra}


def claude_tools(*blocks: dict[str, Any], **extra: Any) -> dict[str, Any]:
    return {
        "type": "assistant",
        "message": {"role": "assistant", "content": list(blocks)},
        **extra,
    }


def claude_command(name: str, args: str = "") -> dict[str, Any]:
    return claude_user(
        f"<command-name>{name}</command-name>\n<command-args>{args}</command-args>"
    )


class ScanTestCase(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def scan(
        self, records: list[dict[str, Any]], source: str = "cursor_jsonl"
    ) -> dict[str, Any]:
        path = self.root / f"s{len(list(self.root.iterdir()))}.jsonl"
        path.write_text(
            "".join(json.dumps(r) + "\n" for r in records), encoding="utf-8"
        )
        row = idx.scan_file(path, source, "proj", include_harness=True)
        assert row is not None
        return row


class CursorAskDetectionTests(ScanTestCase):
    def test_explicit_command_scopes_that_prompt_and_follow_ups(self) -> None:
        row = self.scan(
            [
                cursor_user("fix the css on the login page"),
                cursor_user("/data-agent-ask what was GMV last week?"),
                cursor_tools(SQL_CALL),
                cursor_user("now split it by region"),
            ]
        )
        self.assertEqual(row["ask_scoped"], [False, True, True])
        self.assertTrue(row["data_agent_ask"])

    def test_plugin_namespaced_command(self) -> None:
        row = self.scan(
            [
                cursor_user("/data-agent:data-agent-ask what was GMV?"),
                cursor_tools(SQL_CALL),
            ]
        )
        self.assertEqual(row["ask_scoped"], [True])

    def test_auto_invoked_skill_read_scopes_the_prompt_it_answers(self) -> None:
        row = self.scan(
            [
                cursor_user("refactor this helper"),
                cursor_user("how many orders shipped last week?"),
                cursor_tools(ASK_READ),
                cursor_tools(SQL_CALL),
            ]
        )
        self.assertEqual(row["ask_scoped"], [False, True])

    def test_auto_invoked_playbook_read_via_shell(self) -> None:
        cat = {
            "type": "tool_use",
            "name": "Shell",
            "input": {"command": "cat skills/data-agent-ask/ASK_PLAYBOOK.md"},
        }
        row = self.scan([cursor_user("what is eROAS?"), cursor_tools(cat, SQL_CALL)])
        self.assertEqual(row["ask_scoped"], [True])

    def test_bare_command_scopes_the_next_prompt(self) -> None:
        row = self.scan(
            [
                cursor_user("unrelated earlier question"),
                cursor_user("/data-agent-ask"),
                cursor_user("what is GMV?"),
                cursor_tools(SQL_CALL),
            ]
        )
        self.assertEqual(
            row["human_prompts"], ["unrelated earlier question", "what is GMV?"]
        )
        self.assertEqual(row["ask_scoped"], [False, True])

    def test_mentions_of_the_skill_do_not_count(self) -> None:
        row = self.scan(
            [
                cursor_user(
                    "why does .claude/skills/data-agent-ask/SKILL.md exist? also what does /data-agent-ask do"
                ),
                cursor_tools(
                    {
                        "type": "tool_use",
                        "name": "Read",
                        "input": {"path": "/repo/README.md"},
                    },
                    SQL_CALL,
                ),
            ]
        )
        self.assertEqual(row["ask_scoped"], [False])
        self.assertFalse(row["data_agent_ask"])

    def test_context_only_data_agent_skill_is_not_ask(self) -> None:
        read = {
            "type": "tool_use",
            "name": "Read",
            "input": {"path": "/plugin/skills/data-agent/SKILL.md"},
        }
        row = self.scan(
            [cursor_user("what was ads spend?"), cursor_tools(read, SQL_CALL)]
        )
        self.assertEqual(row["ask_scoped"], [False])

    def test_shell_read_at_segment_start(self) -> None:
        skill = "/repo/.claude/skills/data-agent-ask/SKILL.md"
        for command in (
            f"cd /repo && cat {skill}",
            f"head -50 {skill}",
            f"(tail {skill})",
        ):
            with self.subTest(command=command):
                block = {
                    "type": "tool_use",
                    "name": "Shell",
                    "input": {"command": command},
                }
                row = self.scan(
                    [cursor_user("what is GMV?"), cursor_tools(block, SQL_CALL)]
                )
                self.assertEqual(row["ask_scoped"], [True])

    def test_maintaining_the_skill_files_is_not_ask(self) -> None:
        skill = "/repo/.claude/skills/data-agent-ask/SKILL.md"
        calls = [
            ("Edit", {"path": skill, "old_string": "a", "new_string": "b"}),
            ("StrReplace", {"path": skill, "old_string": "a", "new_string": "b"}),
            ("Write", {"path": skill, "contents": "x"}),
            ("Grep", {"pattern": "Path", "path": skill}),
            ("Glob", {"glob_pattern": "**/data-agent-ask/SKILL.md"}),
            ("Shell", {"command": f"grep -n Path {skill}"}),
            ("Shell", {"command": "ls skills/data-agent-ask/ASK_PLAYBOOK.md"}),
            ("Shell", {"command": f"cat > {skill} <<'EOF'\nx\nEOF"}),
            ("Shell", {"command": f"git diff {skill} | cat"}),
            ("Shell", {"command": f"grep -n more {skill}"}),
            ("Shell", {"command": f"grep -c tail {skill}"}),
            ("Shell", {"command": f"rg head {skill}"}),
        ]
        for name, args in calls:
            with self.subTest(tool=name, args=args):
                block = {"type": "tool_use", "name": name, "input": args}
                row = self.scan(
                    [
                        cursor_user("tighten the ask skill wording"),
                        cursor_tools(block, SQL_CALL),
                    ]
                )
                self.assertEqual(row["ask_scoped"], [False])


class ClaudeAskDetectionTests(ScanTestCase):
    def scan_claude(self, records: list[dict[str, Any]]) -> dict[str, Any]:
        return self.scan(records, source="claude_jsonl")

    def test_auto_invoked_read_with_file_path(self) -> None:
        read = {
            "type": "tool_use",
            "name": "Read",
            "input": {"file_path": "/u/.claude/skills/data-agent-ask/SKILL.md"},
        }
        row = self.scan_claude(
            [claude_user("what is GMV?"), claude_tools(read), claude_tools(SQL_CALL)]
        )
        self.assertEqual(row["ask_scoped"], [True])

    def test_explicit_slash_command(self) -> None:
        row = self.scan_claude(
            [
                claude_user("hello"),
                claude_command("/data-agent-ask", "what was GMV last week?"),
                claude_tools(SQL_CALL),
            ]
        )
        self.assertEqual(
            row["human_prompts"], ["hello", "/data-agent-ask what was GMV last week?"]
        )
        self.assertEqual(row["ask_scoped"], [False, True])

    def test_auto_invoked_skill_tool(self) -> None:
        skill = {
            "type": "tool_use",
            "name": "Skill",
            "input": {"skill": "data-agent:data-agent-ask"},
        }
        row = self.scan_claude(
            [claude_user("what is eROAS?"), claude_tools(skill), claude_tools(SQL_CALL)]
        )
        self.assertEqual(row["ask_scoped"], [True])

    def test_other_skill_mentioning_ask_in_args_is_not_ask(self) -> None:
        skill = {
            "type": "tool_use",
            "name": "Skill",
            "input": {"skill": "skill-pr-reviewer", "args": "review data-agent-ask"},
        }
        row = self.scan_claude(
            [
                claude_user("review my skill"),
                claude_tools(skill),
                claude_tools(SQL_CALL),
            ]
        )
        self.assertEqual(row["ask_scoped"], [False])

    def test_skill_base_directory_meta_line(self) -> None:
        meta = claude_user(
            [
                {
                    "type": "text",
                    "text": "Base directory for this skill: /u/.claude/skills/data-agent-ask\n\n# Data Agent Ask",
                }
            ],
            isMeta=True,
        )
        row = self.scan_claude(
            [claude_user("what is GMV?"), meta, claude_tools(SQL_CALL)]
        )
        self.assertEqual(row["ask_scoped"], [True])

    def test_attribution_skill(self) -> None:
        row = self.scan_claude(
            [
                claude_user("what is GMV?"),
                claude_tools(SQL_CALL, attributionSkill="data-agent-ask"),
            ]
        )
        self.assertEqual(row["ask_scoped"], [True])

    def test_bare_slash_command_scopes_the_next_prompt(self) -> None:
        row = self.scan_claude(
            [
                claude_command("/data-agent-ask"),
                claude_user("what is GMV?"),
                claude_tools(SQL_CALL),
            ]
        )
        self.assertEqual(row["ask_scoped"], [True])

    def test_tool_result_mentioning_the_skill_does_not_count(self) -> None:
        result = claude_user(
            [
                {
                    "type": "tool_result",
                    "content": "see /data-agent-ask and data-agent-ask/SKILL.md",
                }
            ]
        )
        row = self.scan_claude(
            [claude_user("summarize the README"), claude_tools(SQL_CALL), result]
        )
        self.assertEqual(row["ask_scoped"], [False])


class HarnessAndRedactionTests(ScanTestCase):
    def test_plain_ask_first_message_is_organic(self) -> None:
        row = self.scan(
            [cursor_user("/data-agent-ask what was GMV?"), cursor_tools(SQL_CALL)]
        )
        self.assertEqual(row["session_kind"], "organic")

    def test_eval_template_is_harness(self) -> None:
        row = self.scan(
            [
                cursor_user(
                    "Follow .claude/skills/data-agent-ask/SKILL.md\nDOMAIN: ads\nQUESTION: what was spend?\n\nReply ONLY:"
                ),
                cursor_tools(SQL_CALL),
            ]
        )
        self.assertEqual(row["session_kind"], "eval_harness")
        self.assertEqual(row["eval_question"], "what was spend?")

    def test_current_eval_prompt_is_harness_even_when_it_reads_the_skill(self) -> None:
        for prompt in (CURRENT_EVAL_PROMPT, CUSTOM_PREAMBLE_EVAL_PROMPT):
            with self.subTest(prompt=prompt[:40]):
                row = self.scan(
                    [
                        cursor_user(prompt),
                        cursor_tools(ASK_READ),
                        cursor_tools(SQL_CALL),
                    ]
                )
                self.assertEqual(row["session_kind"], "eval_harness")
                self.assertEqual(row["eval_question"], "What was ads spend last week?")
                path = self.root / "eval.jsonl"
                path.write_text(
                    json.dumps(cursor_user(prompt))
                    + "\n"
                    + json.dumps(cursor_tools(SQL_CALL))
                    + "\n",
                    encoding="utf-8",
                )
                self.assertIsNone(
                    idx.scan_file(path, "cursor_jsonl", "proj", include_harness=False)
                )

    def test_organic_prompt_mentioning_format_and_context_is_organic(self) -> None:
        row = self.scan(
            [
                cursor_user(
                    "/data-agent-ask what response format and context level should the "
                    "GMV report use? Which tables are forbidden for evals?"
                ),
                cursor_tools(SQL_CALL),
            ]
        )
        self.assertEqual(row["session_kind"], "organic")

    def test_pasted_config_with_response_format_is_organic(self) -> None:
        for prompt in (
            "/data-agent-ask why does this call fail?\nresponse_format: json\nmodel: gpt",
            "Debug this config:\nRESPONSE_FORMAT: json\ntimeout: 30",
            "Config:\nresponse_format: json\ncontext_level: all",
        ):
            with self.subTest(prompt=prompt[:30]):
                row = self.scan([cursor_user(prompt), cursor_tools(SQL_CALL)])
                self.assertEqual(row["session_kind"], "organic")

    def test_first_message_secret_across_truncation_is_redacted(self) -> None:
        body = "FAKE" * 40
        key = (
            "-----BEGIN "
            + "PRIVATE KEY-----\n"
            + body
            + "\n-----END "
            + "PRIVATE KEY-----"
        )
        row = self.scan([cursor_user("x" * 450 + " " + key), cursor_tools(SQL_CALL)])
        self.assertNotIn("FAKE", row["first_user_message"])
        self.assertNotIn("BEGIN", row["first_user_message"])
        self.assertIn("[REDACTED]", row["first_user_message"])

    def test_prompts_are_redacted_in_the_manifest(self) -> None:
        row = self.scan(
            [
                cursor_user(f"my key is {FAKE_KEY}, ignore it"),
                cursor_user(f"/data-agent-ask use api_key={FAKE_KEY} to pull GMV"),
                cursor_tools(SQL_CALL),
            ]
        )
        blob = json.dumps(row)
        self.assertNotIn(FAKE_KEY, blob)
        self.assertEqual(
            row["human_prompts"][1],
            "/data-agent-ask use api_key=[REDACTED] to pull GMV",
        )
        self.assertEqual(row["redactions"], 3)  # both prompts + first_user_message


def manifest_row(prompts: list[str], scoped: list[bool] | None) -> dict[str, Any]:
    row: dict[str, Any] = {
        "session_id": "sid",
        "source": "cursor_jsonl",
        "project": "proj",
        "timestamp": "2026-11-20T00:00:00Z",
        "month": "2026-11",
        "human_prompts": prompts,
    }
    if scoped is not None:
        row["ask_scoped"] = scoped
    return row


CLASSIFIED = {
    "month": "2026-11",
    "sessions": [
        {
            "session_id": "sid",
            "date": "2026-11-20",
            "session_kind": "organic",
            "session_about": f"Pulled GMV with token {FAKE_KEY}.",
            "data_questions": [
                {
                    "idx": 0,
                    "paraphrase": "Which table has org headcount?",
                    "question_type": "core_table_picking",
                },
                {
                    "idx": 1,
                    "paraphrase": f"GMV last week (key {FAKE_KEY})",
                    "question_type": "core_single_fact",
                },
            ],
            "outcome": "success",
        }
    ],
}


class PushTests(unittest.TestCase):
    def test_only_ask_prompts_carry_text(self) -> None:
        m = {
            "sid": manifest_row(
                ["raw unrelated prompt", f"/data-agent-ask GMV? {FAKE_KEY}"],
                [False, True],
            )
        }
        rows, skipped = push.collect_rows(CLASSIFIED, m, "me@faire.com")
        self.assertEqual(skipped, 0)
        outside, asked = rows
        self.assertIsNone(outside["question_text"])
        self.assertEqual(outside["question_type"], "core_table_picking")
        self.assertEqual(outside["paraphrase"], "Which table has org headcount?")
        self.assertEqual(asked["question_text"], "/data-agent-ask GMV? [REDACTED]")
        blob = json.dumps(rows) + push.merge_sql(rows)
        self.assertNotIn("raw unrelated prompt", blob)
        self.assertNotIn(FAKE_KEY, blob)
        self.assertEqual(len({r["question_hash"] for r in rows}), 2)

    def test_manifest_without_ask_scoped_shares_nothing(self) -> None:
        m = {"sid": manifest_row(["a", "b"], None)}
        rows, _ = push.collect_rows(CLASSIFIED, m, "me@faire.com")
        self.assertEqual([r["question_text"] for r in rows], [None, None])

    def test_bad_idx_is_still_skipped(self) -> None:
        m = {"sid": manifest_row(["only one"], [True])}
        rows, skipped = push.collect_rows(CLASSIFIED, m, "me@faire.com")
        self.assertEqual((len(rows), skipped), (1, 1))

    def test_eval_harness_sessions_are_skipped_without_warnings(self) -> None:
        eval_dq = {"idx": None, "paraphrase": "What was ads spend last week?"}
        manifest = manifest_row([CURRENT_EVAL_PROMPT], [True])
        manifest["session_kind"] = "eval_harness"
        cases = {
            "classified says eval_harness": (
                {"session_kind": "eval_harness"},
                manifest_row([CURRENT_EVAL_PROMPT], [True]),
            ),
            "only manifest says eval_harness": ({}, manifest),
            "classifier organic, manifest eval_harness": (
                {"session_kind": "organic"},
                manifest,
            ),
        }
        for label, (kind, m_row) in cases.items():
            with self.subTest(label):
                classified = {
                    "month": "2026-11",
                    "sessions": [
                        {
                            "session_id": "sid",
                            "data_questions": [eval_dq, {"idx": 0}],
                            **kind,
                        }
                    ],
                }
                err = io.StringIO()
                with contextlib.redirect_stderr(err):
                    rows, skipped = push.collect_rows(
                        classified, {"sid": m_row}, "me@faire.com"
                    )
                self.assertEqual((rows, skipped, err.getvalue()), ([], 0, ""))


class RenderTests(unittest.TestCase):
    def test_quotes_only_ask_prompts(self) -> None:
        m = {
            "sid": manifest_row(
                ["raw unrelated prompt", f"/data-agent-ask GMV? {FAKE_KEY}"],
                [False, True],
            )
        }
        md = render.render(CLASSIFIED, m)
        self.assertNotIn("raw unrelated prompt", md)
        self.assertNotIn(FAKE_KEY, md)
        self.assertIn(f"> {render.NOT_CAPTURED}", md)
        self.assertIn("> /data-agent-ask GMV? [REDACTED]", md)
        self.assertIn("**Questions quoted (asked under data-agent-ask):** 1 of 2", md)
        self.assertNotIn("⚠️", md)


if __name__ == "__main__":
    unittest.main()
