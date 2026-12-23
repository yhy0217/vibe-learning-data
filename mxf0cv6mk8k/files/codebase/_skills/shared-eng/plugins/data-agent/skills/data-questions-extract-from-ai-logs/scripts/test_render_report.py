#!/usr/bin/env python3
"""Tests for render_report.py."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import render_report  # noqa: E402


def session(sid: str, kind: str) -> dict:
    return {
        "session_id": sid,
        "date": "2026-06-01",
        "session_kind": kind,
        "session_about": f"about {sid}",
        "data_questions": [{"idx": 0, "paraphrase": f"question {sid}"}],
        "outcome": "success",
    }


MANIFEST = {
    sid: {"session_id": sid, "human_prompts": [f"prompt {sid}"]}
    for sid in ("org", "ev")
}


class EvalHarnessTests(unittest.TestCase):
    def test_render_excludes_eval_harness_from_organic(self) -> None:
        classified = {
            "month": "2026-06",
            "sessions": [session("org", "organic"), session("ev", "eval_harness")],
        }
        md = render_report.render(classified, MANIFEST)
        self.assertIn("**Organic with a data question:** 1", md)
        self.assertNotIn("prompt ev", md)

    def test_main_counts_exclude_eval_harness_and_exit_zero(self) -> None:
        classified = {
            "month": "2026-06",
            "sessions": [session("org", "organic"), session("ev", "eval_harness")],
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            cpath = root / "c.json"
            cpath.write_text(json.dumps(classified), encoding="utf-8")
            mpath = root / "manifest.jsonl"
            mpath.write_text(
                "".join(json.dumps(m) + "\n" for m in MANIFEST.values()),
                encoding="utf-8",
            )
            out = root / "out.md"
            argv = [
                "render_report.py",
                "--month",
                "2026-06",
                "--manifest",
                str(mpath),
                "--classified",
                str(cpath),
                "--out",
                str(out),
            ]
            import contextlib
            import io

            buf = io.StringIO()
            old = sys.argv
            sys.argv = argv
            try:
                with contextlib.redirect_stdout(buf):
                    code = render_report.main()
            finally:
                sys.argv = old
            self.assertEqual(code, 0)
            self.assertEqual(json.loads(buf.getvalue())["with_data_question"], 1)


if __name__ == "__main__":
    unittest.main()
