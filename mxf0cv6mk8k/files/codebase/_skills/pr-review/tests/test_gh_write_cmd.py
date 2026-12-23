"""Check which command post-comments.py and submit-review.py use to reach GitHub.

Runs the real scripts with PATH set to a temp directory of fake executables that
record their arguments and stdin, so nothing reaches GitHub or 1Password.

Run: python3 -m unittest discover -s plugins/pr-review/tests -v
"""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SKILLS = Path(__file__).resolve().parent.parent / "skills"
POST_COMMENTS = SKILLS / "github-post-pr-comments" / "scripts" / "post-comments.py"
SUBMIT_REVIEW = SKILLS / "github-submit-pr-review" / "scripts" / "submit-review.py"
ENV_VAR = "PR_REVIEW_GH_WRITE_CMD"

FAKE = f"""#!{sys.executable}
import json, os, sys
argv = sys.argv[1:]
is_write = "--input" in argv
call = {{
    "cmd": os.path.basename(sys.argv[0]),
    "argv": argv,
    "stdin": sys.stdin.read() if is_write else None,
}}
with open(os.environ["CALL_LOG"], "a") as log:
    log.write(json.dumps(call) + "\\n")
if is_write:
    if os.environ.get("FAIL_WRITES"):
        sys.exit("write refused")
    print(json.dumps({{"html_url": "https://example.test/review"}}))
else:
    print(json.dumps({{"state": "open", "merged": False, "head_sha": "abc123"}}))
"""

DIFF = """diff --git a/Foo.kt b/Foo.kt
--- a/Foo.kt
+++ b/Foo.kt
@@ -1,1 +1,2 @@
 class Foo
+val x = foo!!
"""

PULL = "repos/Faire/example/pulls/7"
UNSET_LIKE = {"unset": None, "empty": "", "whitespace": " \t\n "}
BAD_COMMANDS = {
    "unclosed quote": "fake-op 'plugin run",
    "missing executable": "no-such-command plugin run -- gh",
    "missing path": "/no/such/dir/fake-op",
    "empty executable": "''",
}


def write_argv(endpoint):
    return ["api", endpoint, "--method", "POST", "--input", "-"]


class GhWriteCmdTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        self.bin = self.tmp / "bin"
        self.bin.mkdir()
        self.log = self.tmp / "calls.jsonl"
        self.diff = self.tmp / "diff.patch"
        self.diff.write_text(DIFF)
        self.add_fake(self.bin / "gh")
        self.add_fake(self.bin / "fake-op")

    def add_fake(self, path):
        path.write_text(FAKE)
        path.chmod(0o755)

    def run_script(self, script, *args, write_cmd=None, stdin="", **extra_env):
        self.log.write_text("")
        env = {"PATH": str(self.bin), "CALL_LOG": str(self.log), **extra_env}
        if write_cmd is not None:
            env[ENV_VAR] = write_cmd
        result = subprocess.run(
            [sys.executable, str(script), *args],
            capture_output=True,
            text=True,
            check=False,
            input=stdin,
            env=env,
            cwd=self.tmp,
        )
        calls = [json.loads(line) for line in self.log.read_text().splitlines()]
        reads = [c for c in calls if c["stdin"] is None]
        writes = [c for c in calls if c["stdin"] is not None]
        return result, reads, writes

    def post_comments(self, mode="--submit", **kwargs):
        data = {
            "pr_number": 7,
            "repo": "Faire/example",
            "head_sha": "abc123",
            "diff_path": str(self.diff),
            "comments": [
                {"file": "Foo.kt", "snippet": "val x = foo!!", "body": "why `!!`?"},
                {"in_reply_to": 99, "body": "thanks — é"},
            ],
        }
        return self.run_script(POST_COMMENTS, mode, stdin=json.dumps(data), **kwargs)

    def submit_review(self, *args, **kwargs):
        argv = ["7", "Faire/example", "APPROVE", "--body", "LGTM.", *args]
        return self.run_script(SUBMIT_REVIEW, *argv, **kwargs)

    def assert_calls(self, calls, cmd, argvs):
        self.assertEqual(
            [(c["cmd"], c["argv"]) for c in calls], [(cmd, argv) for argv in argvs]
        )

    def assert_post_comments_calls(self, reads, writes, cmd, prefix):
        jq = "{state: .state, merged: .merged, head_sha: .head.sha}"
        self.assert_calls(reads, "gh", [["api", PULL, "--jq", jq]])
        self.assert_calls(
            writes,
            cmd,
            [
                prefix + write_argv(f"{PULL}/reviews"),
                prefix + write_argv(f"{PULL}/comments/99/replies"),
            ],
        )
        review = {
            "commit_id": "abc123",
            "event": "COMMENT",
            "body": "",
            "comments": [
                {"path": "Foo.kt", "line": 2, "side": "RIGHT", "body": "why `!!`?"}
            ],
        }
        self.assertEqual(
            [c["stdin"] for c in writes],
            [json.dumps(review), json.dumps({"body": "thanks — é"})],
        )

    def assert_submit_review_calls(self, reads, writes, cmd, prefix):
        jq = "{state: .state, merged: .merged}"
        self.assert_calls(reads, "gh", [["api", PULL, "--jq", jq]])
        self.assert_calls(writes, cmd, [prefix + write_argv(f"{PULL}/reviews")])
        self.assertEqual(
            writes[0]["stdin"], json.dumps({"event": "APPROVE", "body": "LGTM."})
        )

    def test_defaults_to_gh(self):
        for name, value in UNSET_LIKE.items():
            with self.subTest(name, script="post-comments"):
                result, reads, writes = self.post_comments(write_cmd=value)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assert_post_comments_calls(reads, writes, "gh", [])
            with self.subTest(name, script="submit-review"):
                result, reads, writes = self.submit_review(write_cmd=value)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assert_submit_review_calls(reads, writes, "gh", [])

    def test_configured_command_is_used_for_writes_only(self):
        spaced = self.tmp / "dir with space"
        spaced.mkdir()
        self.add_fake(spaced / "fake-op")
        commands = {
            "fake-op plugin run -- gh": ["plugin", "run", "--", "gh"],
            f"'{spaced}/fake-op' 'a b' '$(id)' ';'": ["a b", "$(id)", ";"],
        }
        for value, prefix in commands.items():
            with self.subTest(value, script="post-comments"):
                result, reads, writes = self.post_comments(write_cmd=value)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(json.loads(result.stdout)["status"], "submitted")
                self.assert_post_comments_calls(reads, writes, "fake-op", prefix)
            with self.subTest(value, script="submit-review"):
                result, reads, writes = self.submit_review(write_cmd=value)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(json.loads(result.stdout)["status"], "submitted")
                self.assert_submit_review_calls(reads, writes, "fake-op", prefix)

    def test_bad_command_fails_without_writing(self):
        for name, value in BAD_COMMANDS.items():
            with self.subTest(name, script="post-comments"):
                result, _, writes = self.post_comments(write_cmd=value)
                self.assertEqual(result.returncode, 1)
                self.assertEqual(writes, [])
                error = json.loads(result.stdout)
                self.assertEqual(error["status"], "error")
                self.assertIn(ENV_VAR, error["error"])
                self.assertEqual(result.stderr, f"Error: {error['error']}\n")
            with self.subTest(name, script="submit-review"):
                result, _, writes = self.submit_review(write_cmd=value)
                self.assertEqual(result.returncode, 1)
                self.assertEqual(writes, [])
                error = json.loads(result.stderr)
                self.assertEqual(error["status"], "error")
                self.assertIn(ENV_VAR, error["error"])

    def test_error_does_not_echo_the_configured_value(self):
        for value in ("GH_TOKEN=s3cret gh", "GH_TOKEN='s3cret gh"):
            for run in (self.post_comments, self.submit_review):
                with self.subTest(value, script=run.__name__):
                    result, _, _ = run(write_cmd=value)
                    self.assertEqual(result.returncode, 1)
                    self.assertIn(ENV_VAR, result.stderr)
                    self.assertNotIn("s3cret", result.stdout + result.stderr)

    def test_failed_write_does_not_fall_back_to_gh(self):
        for run in (self.post_comments, self.submit_review):
            with self.subTest(script=run.__name__):
                result, _, writes = run(
                    write_cmd="fake-op plugin run -- gh", FAIL_WRITES="1"
                )
                self.assertEqual(result.returncode, 1)
                self.assertIn("write refused", result.stdout + result.stderr)
                self.assertEqual({c["cmd"] for c in writes}, {"fake-op"})

    def test_dry_run_and_payload_never_write(self):
        for value in ("fake-op plugin run -- gh", *BAD_COMMANDS.values()):
            for mode in ("--dry-run", "--payload"):
                with self.subTest(value, script="post-comments", mode=mode):
                    result, reads, writes = self.post_comments(mode, write_cmd=value)
                    self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertEqual(writes, [])
                    self.assertLessEqual({c["cmd"] for c in reads}, {"gh"})
            with self.subTest(value, script="submit-review", mode="--payload"):
                result, reads, writes = self.submit_review("--payload", write_cmd=value)
                self.assertEqual(result.returncode, 0, result.stderr)
                self.assertEqual(reads + writes, [])


if __name__ == "__main__":
    unittest.main()
