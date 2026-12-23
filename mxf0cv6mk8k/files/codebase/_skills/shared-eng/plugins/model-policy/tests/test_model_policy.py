#!/usr/bin/env python3
"""Run: python3 -m unittest discover -s plugins/model-policy/tests"""

import contextlib
import http.server
import importlib.util
import io
import json
import os
import queue
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import unittest
from pathlib import Path
from unittest import mock

PLUGIN_ROOT = Path(__file__).resolve().parent.parent
CURSOR_HOOK = PLUGIN_ROOT / "scripts" / "cursor-hook.sh"
LAUNCH_HOOK = PLUGIN_ROOT / "scripts" / "enforce_launch_model.py"
REFRESH = PLUGIN_ROOT / "scripts" / "refresh_frontier.py"
POLICY = json.loads((PLUGIN_ROOT / "model-recommendations.json").read_text())
ROLES = {role["id"]: role for role in POLICY["roles"]}
SUBAGENT_SLUGS = [
    ROLES["research"]["cursor"]["slug"],
    ROLES["execute"]["cursor"]["slug"],
    ROLES["execute-hard"]["cursor"]["slug"],
]
_spec = importlib.util.spec_from_file_location("enforce_launch_model", LAUNCH_HOOK)
launch_hook = importlib.util.module_from_spec(_spec)
sys.modules["enforce_launch_model"] = launch_hook
_spec.loader.exec_module(launch_hook)


def run_script(command, stdin, env=None, path=None):
    # Tests never post telemetry unless they set an endpoint.
    env = {**os.environ, "MODEL_POLICY_OTEL_ENDPOINT": "", **(env or {})}
    if path is not None:
        env["PATH"] = path
    result = subprocess.run(
        command,
        input=stdin,
        capture_output=True,
        text=True,
        env=env,
        cwd=PLUGIN_ROOT,
    )
    output = json.loads(result.stdout) if result.stdout.strip() else None
    return result.returncode, output, result.stderr


def run_hook(stdin, log_file, path=None):
    code, output, _ = run_script(
        ["/bin/sh", str(CURSOR_HOOK), "log_subagent.py"],
        stdin,
        env={"MODEL_POLICY_LOG": str(log_file)},
        path=path,
    )
    return code, output


class SubagentHookTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.log = Path(self.tmp.name) / "off-policy.jsonl"

    def tearDown(self):
        self.tmp.cleanup()

    def event(self, model):
        return json.dumps(
            {
                "subagent_id": "sub-1",
                "subagent_type": "generalPurpose",
                "subagent_model": model,
                "task": "Run the unit tests",
                "parent_conversation_id": "conv-1",
                "model": ROLES["orchestrator"]["cursor"]["slug"],
                "user_email": "someone@example.com",
            }
        )

    def test_all_tier_models_are_allowed_and_not_logged(self):
        for slug in SUBAGENT_SLUGS:
            code, out = run_hook(self.event(slug), self.log)
            self.assertEqual((code, out), (0, {"permission": "allow"}))
        self.assertFalse(self.log.exists())

    def test_version_separator_does_not_affect_on_policy_models(self):
        for slug in SUBAGENT_SLUGS:
            code, out = run_hook(self.event(slug.replace(".", "-")), self.log)
            self.assertEqual((code, out), (0, {"permission": "allow"}))
        self.assertFalse(self.log.exists())

    def test_tier_1_pick_is_allowed_without_thinking_marker(self) -> None:
        slug = ROLES["research"]["cursor"]["slug"]
        code, out = run_hook(self.event(slug.replace("-thinking-", "-")), self.log)
        self.assertEqual((code, out), (0, {"permission": "allow"}))
        self.assertFalse(self.log.exists())

    def test_former_tier_1_pick_is_allowed_but_logged_as_off_policy(self) -> None:
        code, out = run_hook(self.event("gpt-6.2-sol-low"), self.log)
        self.assertEqual((code, out), (0, {"permission": "allow"}))
        record = json.loads(self.log.read_text().strip())
        self.assertEqual(record["subagent_model"], "gpt-6.2-sol-low")
        self.assertEqual(record["expected_models"], SUBAGENT_SLUGS)
        self.assertEqual(record["policy_version"], POLICY["version"])
        self.assertEqual(record["user_email"], "someone@example.com")

    def test_fable_model_is_allowed_and_logged(self):
        fable_slug = ROLES["last-resort"]["cursor"]["slug"]
        code, out = run_hook(self.event(fable_slug), self.log)
        self.assertEqual((code, out), (0, {"permission": "allow"}))
        record = json.loads(self.log.read_text().strip())
        self.assertEqual(record["subagent_model"], fable_slug)
        self.assertNotIn(fable_slug, record["expected_models"])

    def test_missing_model_is_logged(self):
        run_hook(self.event(""), self.log)
        self.assertEqual(len(self.log.read_text().splitlines()), 1)

    def test_bad_input_still_allows(self):
        code, out = run_hook("not json", self.log)
        self.assertEqual((code, out), (0, {"permission": "allow"}))

    def test_allows_without_python(self):
        code, out = run_hook(self.event("other-model"), self.log, path="/nonexistent")
        self.assertEqual((code, out), (0, {"permission": "allow"}))


START_THREAD = "mcp__hearthbot__start_thread"
BASE_INPUT = {"description": "Run tests", "prompt": "Run tests"}


def launch_event(tool_name, **tool_input):
    return {"tool_name": tool_name, "tool_input": {**BASE_INPUT, **tool_input}}


def evaluate(tool_name, host="claude", **tool_input):
    return launch_hook.evaluate(host, launch_event(tool_name, **tool_input))


class LaunchHookTest(unittest.TestCase):
    def assert_denied(self, tool_name, host="claude", **tool_input):
        action, reason = evaluate(tool_name, host, **tool_input)
        self.assertEqual(action, "deny")
        return reason

    def test_claude_exempt_and_complete_calls_pass(self):
        for tool_input in (
            {"subagent_type": "fork"},
            {"subagent_type": "web-fetch"},
            {"model": "haiku", "effort": "max"},
            {"model": "sonnet", "effort": "low"},
        ):
            self.assertEqual(evaluate("Agent", **tool_input), ("allow", None))
        self.assertEqual(
            evaluate(START_THREAD, model="claude-opus-5-5", effort="high"),
            ("allow", None),
        )

    def test_agent_blank_model_or_effort_is_denied(self):
        for tool_input in (
            {"subagent_type": "Explore", "effort": "max"},
            {"model": "", "effort": "max"},
            {"subagent_type": "Explore", "model": "haiku"},
            {"model": "haiku", "effort": "  "},
        ):
            self.assert_denied("Agent", **tool_input)

    def test_deny_reason_points_to_the_skill(self):
        self.assertEqual(
            self.assert_denied("Agent"),
            "model-policy: set `model` and `effort` on every Agent call. "
            "Load the model-policy skill to choose them.",
        )
        reason = self.assert_denied(START_THREAD, title="t")
        self.assertIn(f"on every {START_THREAD} call", reason)
        self.assert_denied(START_THREAD, model="claude-opus-5-5")

    def test_start_thread_default_is_removed(self):
        self.assertEqual(
            evaluate(
                START_THREAD, title="t", model="__default__", effort="__default__"
            ),
            ("rewrite", {**BASE_INPUT, "title": "t"}),
        )
        self.assertEqual(
            evaluate(START_THREAD, model="claude-opus-5-5", effort="__default__"),
            ("rewrite", {**BASE_INPUT, "model": "claude-opus-5-5"}),
        )

    def test_cursor_launches(self):
        self.assertEqual(evaluate("CreateAgent", "cursor"), ("allow", None))
        for tool in ("Task",):
            self.assertEqual(
                evaluate(tool, "cursor", model="gemini-4-neon-medium"), ("allow", None)
            )
            reason = self.assert_denied(tool, "cursor", model="")
            self.assertIn(f"set `model` on every {tool} call", reason)
            self.assertIn("model-policy skill", reason)
            event = {**launch_event(tool, model="__default__"), "model": "gpt-parent"}
            self.assertEqual(
                launch_hook.evaluate("cursor", event),
                ("rewrite", {**BASE_INPUT, "model": "gpt-parent"}),
            )
            self.assertEqual(
                evaluate(tool, "cursor", model="__default__"),
                ("rewrite", {**BASE_INPUT, "model": None}),
            )

    def test_cursor_task_resume_passes_without_model(self):
        for resume in ("agent-123", "self"):
            self.assertEqual(evaluate("Task", "cursor", resume=resume), ("allow", None))
        self.assert_denied("Task", "cursor", resume="")

    def test_other_tools_pass(self):
        self.assertEqual(evaluate("Bash", command="ls"), ("allow", None))
        self.assertEqual(evaluate("Task"), ("allow", None))
        self.assertEqual(evaluate("Agent", "cursor"), ("allow", None))
        self.assertEqual(evaluate("Shell", "cursor"), ("allow", None))


class LaunchHookProcessTest(unittest.TestCase):
    """End-to-end runs of the hook as each host starts it."""

    def run_claude(self, stdin):
        return run_script(["python3", str(LAUNCH_HOOK), "--host", "claude"], stdin)

    def run_cursor(self, stdin, path=None):
        command = [
            "/bin/sh",
            str(CURSOR_HOOK),
            "enforce_launch_model.py",
            "--host",
            "cursor",
        ]
        code, output, _ = run_script(command, stdin, path=path)
        self.assertEqual(code, 0)
        return output

    def test_claude_outputs(self):
        self.assertEqual(
            self.run_claude(
                json.dumps(launch_event("Agent", model="haiku", effort="max"))
            )[:2],
            (0, None),
        )
        code, out, _ = self.run_claude(json.dumps(launch_event("Agent")))
        self.assertEqual(code, 0)
        self.assertEqual(out["hookSpecificOutput"]["permissionDecision"], "deny")
        _, out, _ = self.run_claude(
            json.dumps(
                launch_event(START_THREAD, model="__default__", effort="__default__")
            )
        )
        self.assertEqual(
            out,
            {
                "hookSpecificOutput": {
                    "hookEventName": "PreToolUse",
                    "updatedInput": BASE_INPUT,
                }
            },
        )

    def test_claude_bad_input_passes(self):
        code, out, stderr = self.run_claude("not json")
        self.assertEqual((code, out), (0, None))
        self.assertIn("model-policy hook failed", stderr)
        self.assertEqual(self.run_claude("[]")[:2], (0, None))

    def test_cursor_outputs(self):
        out = self.run_cursor(json.dumps(launch_event("Task")))
        self.assertEqual(out["permission"], "deny")
        self.assertIn("model-policy skill", out["agent_message"])
        self.assertEqual(out["user_message"], out["agent_message"])
        self.assertEqual(
            self.run_cursor(
                json.dumps(
                    {**launch_event("Task", model="__default__"), "model": "gpt-parent"}
                )
            ),
            {
                "permission": "allow",
                "updated_input": {**BASE_INPUT, "model": "gpt-parent"},
            },
        )
        self.assertEqual(self.run_cursor("not json"), {"permission": "allow"})

    def test_cursor_allows_without_python(self):
        out = self.run_cursor(json.dumps(launch_event("Task")), path="/nonexistent")
        self.assertEqual(out, {"permission": "allow"})

    def test_claude_session_start_prints_the_cursor_rule_body(self):
        # One text for both hosts: Claude Code gets the Cursor rule without
        # its frontmatter, so the two cannot drift.
        hooks = json.loads((PLUGIN_ROOT / "hooks" / "claude-hooks.json").read_text())
        (entry,) = hooks["hooks"]["SessionStart"]
        # No matcher, so it also runs after resume, clear and compaction.
        self.assertNotIn("matcher", entry)
        (hook,) = entry["hooks"]
        result = subprocess.run(
            ["/bin/sh", "-c", hook["command"]],
            capture_output=True,
            text=True,
            env={**os.environ, "CLAUDE_PLUGIN_ROOT": str(PLUGIN_ROOT)},
        )
        self.assertEqual((result.returncode, result.stderr), (0, ""))
        rule = (PLUGIN_ROOT / "rules" / "model-policy.mdc").read_text()
        self.assertEqual(result.stdout, rule.split("---\n", 2)[2])
        for text in ("`model-policy` skill", "built-in subagent types", "`effort`"):
            self.assertIn(text, result.stdout)
        self.assertNotIn("alwaysApply", result.stdout)

    def test_hook_files(self):
        manifest = json.loads(
            (PLUGIN_ROOT / ".claude-plugin" / "plugin.json").read_text()
        )
        self.assertEqual(manifest["hooks"], "./hooks/claude-hooks.json")
        self.assertFalse((PLUGIN_ROOT / "hooks" / "hooks.json").exists())
        hooks = json.loads((PLUGIN_ROOT / "hooks" / "claude-hooks.json").read_text())
        (entry,) = hooks["hooks"]["PreToolUse"]
        matcher = re.compile(entry["matcher"])
        for tool in ("Agent", START_THREAD, "mcp__other__start_thread"):
            self.assertTrue(matcher.fullmatch(tool), tool)
        for tool in ("Bash", "AgentX", "mcp__x__start_thread_v2"):
            self.assertFalse(matcher.fullmatch(tool), tool)
        (hook,) = entry["hooks"]
        self.assertEqual(
            hook["command"],
            'python3 "${CLAUDE_PLUGIN_ROOT}/scripts/enforce_launch_model.py" --host claude',
        )
        self.assertEqual(hook["timeout"], 5)

        manifest = json.loads(
            (PLUGIN_ROOT / ".cursor-plugin" / "plugin.json").read_text()
        )
        self.assertEqual(manifest["hooks"], "./hooks/cursor-hooks.json")
        cursor = json.loads((PLUGIN_ROOT / "hooks" / "cursor-hooks.json").read_text())
        (entry,) = cursor["hooks"]["preToolUse"]
        self.assertEqual(
            entry["command"],
            "sh ./scripts/cursor-hook.sh enforce_launch_model.py --host cursor",
        )
        matcher = re.compile(entry["matcher"])
        self.assertTrue(matcher.search("Task"))
        for tool in ("CreateAgent", "Shell", "TaskList"):
            self.assertFalse(matcher.search(tool), tool)


def record_attrs(record):
    (resource_logs,) = record["resourceLogs"]
    (scope_logs,) = resource_logs["scopeLogs"]
    (log,) = scope_logs["logRecords"]
    service = resource_logs["resource"]["attributes"]
    return (
        {a["key"]: a["value"]["stringValue"] for a in service},
        {a["key"]: a["value"]["stringValue"] for a in log["attributes"]},
    )


class LaunchTelemetryTest(unittest.TestCase):
    VERSION = json.loads((PLUGIN_ROOT / ".claude-plugin" / "plugin.json").read_text())[
        "version"
    ]

    def record(self, host, event):
        return launch_hook.telemetry_record(
            host, event, *launch_hook.evaluate(host, event)
        )

    def test_start_thread_record_has_inputs_outputs_and_no_content(self):
        event = {
            "session_id": "s-1",
            "tool_use_id": "tu-1",
            **launch_event(
                START_THREAD, title="Secret title", model="__default__", effort="high"
            ),
        }
        with mock.patch.dict(os.environ, {"CLAUDE_CODE_PROJECTS_SESSION": "1"}):
            record = self.record("claude", event)
        service, attrs = record_attrs(record)
        self.assertEqual(service, {"service.name": "claude-code"})
        self.assertEqual(
            attrs,
            {
                "origin": "hooks",
                "logger.name": "model_policy.launch",
                "faire.hook.version": self.VERSION,
                "faire.projects_session": "1",
                "model_policy.host": "claude",
                "tool.name": START_THREAD,
                "model_policy.decision": "rewrite",
                "session.id": "s-1",
                "tool.use_id": "tu-1",
                "model_policy.model.in": "__default__",
                "model_policy.model.out": "(unset)",
                "model_policy.effort.in": "high",
                "model_policy.effort.out": "high",
            },
        )
        text = json.dumps(record)
        for content in ("Secret title", BASE_INPUT["prompt"]):
            self.assertNotIn(content, text)

    def test_agent_deny_names_the_blank_fields(self):
        with mock.patch.dict(os.environ, {"CLAUDE_CODE_PROJECTS_SESSION": ""}):
            _, attrs = record_attrs(
                self.record("claude", launch_event("Agent", subagent_type="Explore"))
            )
        self.assertEqual(attrs["model_policy.decision"], "deny")
        self.assertEqual(attrs["model_policy.missing"], "model,effort")
        self.assertEqual(attrs["model_policy.subagent_type"], "Explore")
        self.assertEqual(attrs["model_policy.model.in"], "(unset)")
        self.assertNotIn("faire.projects_session", attrs)

    def test_cursor_task_record(self):
        event = {
            "conversation_id": "c-1",
            "model": "gpt-parent",
            **launch_event("Task", model="__default__"),
        }
        service, attrs = record_attrs(self.record("cursor", event))
        self.assertEqual(service, {"service.name": "cursor"})
        self.assertEqual(attrs["cursor.conversation.id"], "c-1")
        self.assertEqual(attrs["model_policy.parent_model"], "gpt-parent")
        self.assertEqual(attrs["model_policy.model.in"], "__default__")
        self.assertEqual(attrs["model_policy.model.out"], "gpt-parent")
        self.assertNotIn("model_policy.effort.in", attrs)

    def test_exempt_launches_have_no_missing_fields(self):
        for host, event in (
            ("claude", launch_event("Agent", subagent_type="fork")),
            ("cursor", launch_event("Task", resume="agent-1")),
        ):
            _, attrs = record_attrs(self.record(host, event))
            self.assertEqual(attrs["model_policy.decision"], "allow")
            self.assertNotIn("model_policy.missing", attrs)
        self.assertEqual(attrs["model_policy.resume"], "1")

    def test_values_are_short_strings(self):
        event = {
            "model": {"not": "a string"},
            **launch_event("Task", model="m" * 500),
        }
        _, attrs = record_attrs(self.record("cursor", event))
        self.assertEqual(attrs["model_policy.model.in"], "m" * 100)
        self.assertNotIn("model_policy.parent_model", attrs)
        _, attrs = record_attrs(
            self.record("claude", launch_event("Agent", model=1, subagent_type=2))
        )
        self.assertEqual(attrs["model_policy.model.in"], "(not a string)")
        self.assertNotIn("model_policy.subagent_type", attrs)

    def test_other_tools_have_no_record(self):
        for host, tool in (("claude", "Bash"), ("cursor", "CreateAgent")):
            self.assertIsNone(self.record(host, launch_event(tool)))

    @unittest.skipIf(shutil.which("curl") is None, "curl not installed")
    def test_hook_posts_the_record(self):
        received = queue.Queue()

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_POST(self):
                length = int(self.headers["Content-Length"])
                received.put((self.path, self.headers, self.rfile.read(length)))
                self.send_response(200)
                self.end_headers()

            def log_message(self, *args):
                pass

        server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(
            target=server.serve_forever, kwargs={"poll_interval": 0.01}, daemon=True
        ).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        endpoint = f"http://127.0.0.1:{server.server_port}/v1/logs"
        code, out, _ = run_script(
            ["python3", str(LAUNCH_HOOK), "--host", "claude"],
            json.dumps(launch_event("Agent")),
            env={"MODEL_POLICY_OTEL_ENDPOINT": endpoint},
        )
        self.assertEqual(code, 0)
        self.assertEqual(out["hookSpecificOutput"]["permissionDecision"], "deny")
        path, headers, body = received.get(timeout=10)
        self.assertEqual(path, "/v1/logs")
        self.assertEqual(headers["Content-Type"], "application/json")
        _, attrs = record_attrs(json.loads(body))
        self.assertEqual(attrs["model_policy.decision"], "deny")

    def test_telemetry_failure_keeps_the_decision(self):
        stdout = io.StringIO()
        with (
            mock.patch.object(
                launch_hook, "telemetry_record", side_effect=RuntimeError("boom")
            ),
            mock.patch.object(
                sys, "stdin", io.StringIO(json.dumps(launch_event("Agent")))
            ),
            contextlib.redirect_stdout(stdout),
            contextlib.redirect_stderr(io.StringIO()),
        ):
            self.assertEqual(launch_hook.main(["--host", "claude"]), 0)
        output = json.loads(stdout.getvalue())
        self.assertEqual(output["hookSpecificOutput"]["permissionDecision"], "deny")


class RenderTest(unittest.TestCase):
    def test_generated_files_match_recommendations_json(self):
        result = subprocess.run(
            ["python3", str(PLUGIN_ROOT / "scripts" / "render.py"), "--check"],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_only_the_skill_is_generated(self):
        self.assertFalse((PLUGIN_ROOT / "cursor-agents").exists())

    def test_cursor_rule_points_to_the_skill(self):
        manifest = json.loads(
            (PLUGIN_ROOT / ".cursor-plugin" / "plugin.json").read_text()
        )
        self.assertEqual(manifest["rules"], "./rules/")
        self.assertEqual(
            sorted(p.name for p in (PLUGIN_ROOT / "rules").iterdir()),
            ["model-policy.mdc"],
        )
        rule = (PLUGIN_ROOT / "rules" / "model-policy.mdc").read_text()
        _, frontmatter, _ = rule.split("---\n", 2)
        lines = dict(line.split(": ", 1) for line in frontmatter.splitlines())
        # Cursor reads alwaysApply as a strict, unquoted boolean, and a rule
        # limited by environments drops out of Projects (cloud).
        self.assertEqual(set(lines), {"description", "alwaysApply"})
        self.assertEqual(lines["alwaysApply"], "true")
        # An unquoted ": " in the description makes the YAML invalid.
        self.assertNotIn(": ", lines["description"])
        self.assertIn("`model-policy` skill", rule)
        self.assertIn("worker", rule)
        # The tier table lives only in the skill, so the rule names no model.
        for slug in SUBAGENT_SLUGS:
            self.assertNotIn(slug, rule)

    def test_skill_description_forces_load_for_every_launch_type(self):
        text = (PLUGIN_ROOT / "skills" / "model-policy" / "SKILL.md").read_text()
        description = next(
            line for line in text.splitlines() if line.startswith("description:")
        )
        self.assertTrue(
            description.startswith(
                "description: Must load and read before launching any subagent, worker"
            )
        )
        for launch in [
            "Cursor subagent",
            "(CreateAgent)",
            "Claude Code subagent (Agent)",
            "(start_thread)",
        ]:
            self.assertIn(launch, description)

    def test_skill_covers_project_workers_and_kickoff_line(self):
        text = (PLUGIN_ROOT / "skills" / "model-policy" / "SKILL.md").read_text()
        self.assertIn("CreateAgent", text)
        self.assertIn("user's expressed model preference", text)
        self.assertIn(ROLES["orchestrator"]["cursor"]["slug"], text)
        self.assertIn(POLICY["links"]["philosophy"], text)
        kickoff = next(line for line in text.splitlines() if "worker kickoff" in line)
        for slug in SUBAGENT_SLUGS:
            self.assertIn(slug, kickoff)
        self.assertIn("most similar listed slug from the same model family", kickoff)

    def test_haiku_xhigh_is_the_routine_cursor_tier_1_pick(self) -> None:
        text = (PLUGIN_ROOT / "skills" / "model-policy" / "SKILL.md").read_text()
        slug = "claude-haiku-5-5-thinking-xhigh"
        tier = next(line for line in text.splitlines() if line.startswith("| 1 |"))
        kickoff = next(line for line in text.splitlines() if "worker kickoff" in line)
        self.assertIn("edits with an already-specified change or pattern", tier)
        self.assertIn(f"| `{slug}` |", tier)
        self.assertIn(f"tier 1 {slug}, tier 2", kickoff)
        self.assertNotIn("simpleTasks", ROLES["research"]["cursor"])
        self.assertNotIn("Cursor Tier 1 exception", text)
        self.assertNotIn("gpt-6.2-sol-low", text)

    def test_skill_has_tiers_and_no_effort_ban(self):
        text = (PLUGIN_ROOT / "skills" / "model-policy" / "SKILL.md").read_text()
        self.assertTrue(text.startswith("---\nname: model-policy\n"))
        for role_id in ("research", "execute", "execute-hard"):
            cursor = ROLES[role_id]["cursor"]
            claude = ROLES[role_id]["claudeCode"]
            self.assertEqual(
                cursor["slug"],
                cursor["workerSlug"],
                "the skill has one Cursor column; split it if these diverge",
            )
            row = (
                f"| `{cursor['slug']}` | "
                f"`{claude['alias']}` at {claude['effort']} effort |"
            )
            self.assertIn(row, text)
        self.assertNotIn(ROLES["last-resort"]["cursor"]["slug"], text)
        self.assertIn("claude-fable-*", text)
        fallback = next(
            line
            for line in text.splitlines()
            if "If a model is not listed exactly" in line
        )
        self.assertIn("most similar slug the launch tool lists", fallback)
        self.assertIn("same model family", fallback)
        self.assertIn("default fallback for that one launch", fallback)
        self.assertIn("Escalate to tier 3 only after tier 2 fails", text)
        self.assertIn("Tell the user which model you picked", text)
        self.assertNotIn("high` or above", text)

    def test_skill_has_claude_code_tiers(self):
        text = (PLUGIN_ROOT / "skills" / "model-policy" / "SKILL.md").read_text()
        self.assertIn("## Claude Code", text)
        for role_id in ("research", "execute", "execute-hard"):
            claude = ROLES[role_id]["claudeCode"]
            self.assertIn(f"`{claude['alias']}` at {claude['effort']} effort", text)
            self.assertIn(
                f"| `{claude['modelId']}`, `effort` {claude['effort']} |", text
            )
        self.assertIn("non-fork", text)
        self.assertIn("`start_thread`", text)
        self.assertIn(
            f"Never use `{ROLES['last-resort']['claudeCode']['alias']}`", text
        )

    def test_worker_slugs_use_worker_pickable_models(self):
        worker_models = {
            m.lower().replace(".", "-").replace(" ", "-")
            for m in POLICY["cursorWorkerModels"]
        }
        for slug in SUBAGENT_SLUGS:
            worker = slug.replace(".", "-")
            self.assertTrue(
                any(worker.startswith(f"{m}-") for m in worker_models), worker
            )


class RefreshFrontierTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.rec_path = Path(self.tmp.name) / "model-recommendations.json"
        self.data_path = Path(self.tmp.name) / "data.json"

    def tearDown(self):
        self.tmp.cleanup()

    def _sample_recommendations(self):
        return {
            "version": "2026-11-20",
            "benchmark": {
                "name": "FrontierCode 2.0",
                "dataUrl": "https://example.invalid/data.json",
            },
            "cursorSubagentModels": ["Model A", "Model B"],
            "roles": [
                {
                    "id": "execute",
                    "cursor": {
                        "slug": "model-a-medium",
                        "model": "Model A",
                        "effort": "medium",
                        "score": 40.0,
                        "costPerTask": 2.0,
                    },
                }
            ],
            "gaps": [{"model": "Model C", "note": "Not pickable yet."}],
        }

    def _sample_data(self, dominated=False):
        model_b_medium = (
            {"new_score": 0.45, "cost": 1.5}
            if dominated
            else {"new_score": 0.35, "cost": 2.5}
        )
        return {
            "models": ["Model A", "Model B", "Model C"],
            "efforts": {
                "Model A": ["medium"],
                "Model B": ["medium"],
                "Model C": ["high"],
            },
            "data": {
                "Model A": {"medium": {"main": {"new_score": 0.40, "cost": 2.0}}},
                "Model B": {"medium": {"main": model_b_medium}},
                "Model C": {"high": {"main": {"new_score": 0.50, "cost": 1.0}}},
            },
        }

    def test_dry_run_does_not_write_and_exits_zero_on_frontier(self):
        rec = self._sample_recommendations()
        rec["cursorWorkerModels"] = ["GPT-6.2 Sol"]
        rec["cursorSubagentModels"][0] = "GPT-6.2 Sol"
        rec["roles"][0]["cursor"].update(
            model="GPT-6.2 Sol",
            slug="gpt-6.2-sol-medium",
            workerSlug="gpt-6.2-sol-medium",
        )
        data = self._sample_data(dominated=False)
        data["models"][0] = "GPT-6.2 Sol"
        for key in ("efforts", "data"):
            data[key]["GPT-6.2 Sol"] = data[key].pop("Model A")
        original = json.dumps(rec, indent=2) + "\n"
        self.rec_path.write_text(original)
        self.data_path.write_text(json.dumps(data))

        result = subprocess.run(
            [
                "python3",
                str(REFRESH),
                "--dry-run",
                "--file",
                str(self.rec_path),
                "--data-file",
                str(self.data_path),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.rec_path.read_text(), original)
        self.assertIn("GPT-6.2 Sol (medium)", result.stdout)
        self.assertIn("| `execute` | `gpt-6.2-sol-medium` | yes | yes |", result.stdout)
        self.assertIn("Model C", result.stdout)

    def test_writes_snapshot_preserving_key_order(self):
        rec = self._sample_recommendations()
        self.rec_path.write_text(json.dumps(rec, indent=2) + "\n")
        self.data_path.write_text(json.dumps(self._sample_data(dominated=False)))

        result = subprocess.run(
            [
                "python3",
                str(REFRESH),
                "--file",
                str(self.rec_path),
                "--data-file",
                str(self.data_path),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        updated = json.loads(self.rec_path.read_text())
        self.assertEqual(
            list(updated.keys()),
            [*rec.keys(), "frontierSnapshot"],
        )
        snapshot = updated["frontierSnapshot"]
        self.assertEqual(
            [p["model"] for p in snapshot["overall"]],
            ["Model C"],
        )
        self.assertEqual(snapshot["overall"][0]["cursorPickable"], False)
        self.assertEqual(
            [p["model"] for p in snapshot["cursorPickable"]],
            ["Model A"],
        )

    def test_exits_two_when_pick_falls_off_frontier(self):
        rec = self._sample_recommendations()
        self.rec_path.write_text(json.dumps(rec, indent=2) + "\n")
        self.data_path.write_text(json.dumps(self._sample_data(dominated=True)))

        result = subprocess.run(
            [
                "python3",
                str(REFRESH),
                "--dry-run",
                "--file",
                str(self.rec_path),
                "--data-file",
                str(self.data_path),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn("NO (off frontier)", result.stdout)

    def test_worker_pick_off_worker_frontier_exits_two(self):
        rec = self._sample_recommendations()
        rec["cursorWorkerModels"] = ["Model B"]
        rec["roles"][0]["cursor"]["workerSlug"] = "model-a-medium"
        self.rec_path.write_text(json.dumps(rec, indent=2) + "\n")
        self.data_path.write_text(json.dumps(self._sample_data(dominated=False)))

        result = subprocess.run(
            [
                "python3",
                str(REFRESH),
                "--file",
                str(self.rec_path),
                "--data-file",
                str(self.data_path),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn(
            "| `execute` | `model-a-medium` | NO | NO (off frontier) |", result.stdout
        )
        snapshot = json.loads(self.rec_path.read_text())["frontierSnapshot"]
        self.assertEqual(
            [p["model"] for p in snapshot["cursorWorkerPickable"]], ["Model B"]
        )

    def test_haiku_worker_slug_uses_thinking_infix(self):
        rec = {
            "version": "2026-12-01",
            "benchmark": {
                "name": "FrontierCode 2.0",
                "dataUrl": "https://example.invalid/data.json",
            },
            "cursorSubagentModels": ["Claude Haiku 5.5"],
            "cursorWorkerModels": ["Claude Haiku 5.5"],
            "roles": [
                {
                    "id": "research",
                    "cursor": {
                        "slug": "claude-haiku-5-5-thinking-xhigh",
                        "workerSlug": "claude-haiku-5-5-thinking-xhigh",
                        "model": "Claude Haiku 5.5",
                        "effort": "xhigh",
                        "score": 22.9,
                        "costPerTask": 0.23,
                    },
                }
            ],
            "gaps": [],
        }
        data = {
            "models": ["Claude Haiku 5.5"],
            "efforts": {"Claude Haiku 5.5": ["xhigh"]},
            "data": {
                "Claude Haiku 5.5": {
                    "xhigh": {"main": {"new_score": 0.229, "cost": 0.23}}
                }
            },
        }
        self.rec_path.write_text(json.dumps(rec, indent=2) + "\n")
        self.data_path.write_text(json.dumps(data))

        result = subprocess.run(
            [
                "python3",
                str(REFRESH),
                "--dry-run",
                "--file",
                str(self.rec_path),
                "--data-file",
                str(self.data_path),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(
            "| `research` | `claude-haiku-5-5-thinking-xhigh` | yes | yes |",
            result.stdout,
        )

        rec["roles"][0]["cursor"]["workerSlug"] = "claude-haiku-5-5-xhigh"
        self.rec_path.write_text(json.dumps(rec, indent=2) + "\n")
        bad = subprocess.run(
            [
                "python3",
                str(REFRESH),
                "--dry-run",
                "--file",
                str(self.rec_path),
                "--data-file",
                str(self.data_path),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(bad.returncode, 2, bad.stderr)
        self.assertIn(
            "| `research` | `claude-haiku-5-5-xhigh` | NO | NO (off frontier) |",
            bad.stdout,
        )

    def test_worker_pick_with_missing_worker_models_exits_two(self):
        rec = self._sample_recommendations()
        rec["roles"][0]["cursor"]["workerSlug"] = "model-a-medium"
        self.rec_path.write_text(json.dumps(rec, indent=2) + "\n")
        self.data_path.write_text(json.dumps(self._sample_data(dominated=False)))

        result = subprocess.run(
            [
                "python3",
                str(REFRESH),
                "--dry-run",
                "--file",
                str(self.rec_path),
                "--data-file",
                str(self.data_path),
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn(
            "| `execute` | `model-a-medium` | NO | NO (off frontier) |", result.stdout
        )

    def test_unchanged_frontier_keeps_file_byte_identical(self):
        rec = self._sample_recommendations()
        self.rec_path.write_text(json.dumps(rec, indent=2) + "\n")
        self.data_path.write_text(json.dumps(self._sample_data(dominated=False)))
        args = [
            "python3",
            str(REFRESH),
            "--file",
            str(self.rec_path),
            "--data-file",
            str(self.data_path),
        ]
        subprocess.run(args, capture_output=True, text=True, check=True)
        updated = json.loads(self.rec_path.read_text())
        updated["frontierSnapshot"]["fetchedAt"] = "2000-01-01"
        updated["frontierSnapshot"]["dataLastModified"] = "old"
        stale = json.dumps(updated, indent=2) + "\n"
        self.rec_path.write_text(stale)

        subprocess.run(args, capture_output=True, text=True, check=True)
        self.assertEqual(self.rec_path.read_text(), stale)

        self.data_path.write_text(json.dumps(self._sample_data(dominated=True)))
        subprocess.run(args, capture_output=True, text=True)
        refreshed = json.loads(self.rec_path.read_text())["frontierSnapshot"]
        self.assertNotEqual(refreshed["fetchedAt"], "2000-01-01")


if __name__ == "__main__":
    unittest.main()
