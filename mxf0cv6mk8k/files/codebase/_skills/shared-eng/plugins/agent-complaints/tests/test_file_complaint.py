import json
import os
import subprocess
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

PLUGIN = Path(__file__).resolve().parent.parent
RULE = PLUGIN / "rules" / "agent-complaints.mdc"
SKILL = PLUGIN / "skills" / "agent-complaints" / "SKILL.md"
SCRIPT = PLUGIN / "skills" / "agent-complaints" / "scripts" / "file_complaint.py"

ARGS = [
    "--blocker", "npm install fails with 403 <registry>",
    "--goal", "run frontend tests",
    "--where", "npm registry npm.example.com, package @faire/ui",
    "--tried", 'E403 "forbidden" & retried',
    "--fix", "registry token in env",
    "--workaround", "none",
    "--category", "access",
    "--scope", "faire",
]  # fmt: skip


class Capture(BaseHTTPRequestHandler):
    bodies: list = []
    status = 200
    response = b'{"ok":true}'

    def do_POST(self):
        length = int(self.headers["Content-Length"])
        Capture.bodies.append(json.loads(self.rfile.read(length)))
        self.send_response(Capture.status)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(Capture.response)

    def log_message(self, *args):
        pass


def run(env: dict, cwd: str | None = None) -> str:
    full_env = {
        k: v for k, v in os.environ.items() if not k.startswith("AGENT_COMPLAINTS_")
    }
    full_env.update(env)
    out = subprocess.run(
        [sys.executable, str(SCRIPT), *ARGS],
        capture_output=True,
        text=True,
        env=full_env,
        cwd=cwd,
        timeout=30,
        check=True,
    )
    return out.stdout


def post(status: int, response: bytes, log: Path) -> str:
    Capture.bodies = []
    Capture.status = status
    Capture.response = response
    server = HTTPServer(("127.0.0.1", 0), Capture)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        return run(
            {
                "AGENT_COMPLAINTS_SLACK_WEBHOOK_URL": f"http://127.0.0.1:{server.server_port}/hook",
                "AGENT_COMPLAINTS_LOG": str(log),
                "CURSOR_CONVERSATION_ID": "bc-test",
            }
        )
    finally:
        server.shutdown()
        server.server_close()


class FileComplaintTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.log = Path(self.tmp.name) / "complaints.jsonl"

    def tearDown(self):
        self.tmp.cleanup()

    def test_sends_only_plain_text_field(self):
        stdout = post(200, b'{"ok":true}', self.log)
        self.assertIn("agent-complaints: filed", stdout)
        self.assertFalse(self.log.exists())
        self.assertEqual(len(Capture.bodies), 1)
        self.assertEqual(set(Capture.bodies[0]), {"text"})
        text = Capture.bodies[0]["text"]
        self.assertIn(
            "Blocker (access, faire): npm install fails with 403 <registry>", text
        )
        self.assertIn('E403 "forbidden" & retried', text)
        self.assertIn("Where: npm registry npm.example.com, package @faire/ui", text)
        self.assertIn("run: https://cursor.com/agents/bc-test", text)
        self.assertNotIn("&lt;", text)
        self.assertNotIn("&amp;", text)

    def test_any_2xx_with_ok_true_is_success(self):
        stdout = post(202, b'{"ok":true}', self.log)
        self.assertIn("agent-complaints: filed", stdout)

    def test_ok_false_falls_back_to_log(self):
        stdout = post(200, b'{"ok":false,"error":"invalid_trigger"}', self.log)
        self.assertIn("post rejected", stdout)
        self.assertIn("NOT SENT", stdout)
        self.assertTrue(self.log.exists())

    def test_non_json_body_falls_back_to_log(self):
        stdout = post(200, b"ok", self.log)
        self.assertIn("NOT SENT", stdout)
        self.assertTrue(self.log.exists())

    def test_http_error_falls_back_to_log(self):
        stdout = post(404, b'{"ok":false}', self.log)
        self.assertIn("post failed", stdout)
        self.assertIn("NOT SENT", stdout)

    def test_falls_back_to_log_without_webhook(self):
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / "complaints.jsonl"
            stdout = run({"AGENT_COMPLAINTS_LOG": str(log)})
            self.assertIn("NOT SENT", stdout)
            record = json.loads(log.read_text().strip())
        self.assertEqual(record["category"], "access")
        self.assertEqual(record["scope"], "faire")
        self.assertEqual(record["tried"], 'E403 "forbidden" & retried')
        self.assertNotRegex(record["repo"], r"//[^/]*@")

    def test_local_context_outside_git_repo(self):
        with tempfile.TemporaryDirectory() as tmp:
            gitconfig = Path(tmp) / "gitconfig"
            gitconfig.write_text("[user]\n\temail = dev@example.com\n")
            work = Path(tmp) / "work"
            work.mkdir()
            log = Path(tmp) / "complaints.jsonl"
            run(
                {
                    "AGENT_COMPLAINTS_LOG": str(log),
                    "CURSOR_CONVERSATION_ID": "538adfef-local",
                    "CURSOR_CLOUD_AGENT_USER_EMAIL_ADDRESS": "",
                    "GIT_CONFIG_GLOBAL": str(gitconfig),
                    "GIT_CONFIG_NOSYSTEM": "1",
                    "GIT_CEILING_DIRECTORIES": tmp,
                },
                cwd=str(work),
            )
            record = json.loads(log.read_text().strip())
        self.assertEqual(record["user"], "dev@example.com")
        self.assertEqual(record["run"], "local Cursor conversation 538adfef-local")
        self.assertEqual(record["repo"], "")
        self.assertTrue(record["cwd"].endswith("work"))
        self.assertTrue(record["os"])
        self.assertEqual(
            record["where"], "npm registry npm.example.com, package @faire/ui"
        )


class SkillDocsTest(unittest.TestCase):
    def test_skill_points_to_script_and_env_var(self):
        text = SKILL.read_text()
        self.assertIn("scripts/file_complaint.py", text)
        self.assertIn("AGENT_COMPLAINTS_SLACK_WEBHOOK_URL", text)
        self.assertNotIn("hooks.slack.com", text)

    def test_rule_points_to_skill(self):
        self.assertIn("`agent-complaints` skill", RULE.read_text())


class WorkerKickoffTest(unittest.TestCase):
    def test_rule_asks_coordinators_to_relay_worker_blockers(self):
        text = RULE.read_text()
        self.assertIn("CreateAgent", text)
        self.assertIn("Add this line to each kickoff", text)
        self.assertIn("File the ones they report.", text)


if __name__ == "__main__":
    unittest.main()
