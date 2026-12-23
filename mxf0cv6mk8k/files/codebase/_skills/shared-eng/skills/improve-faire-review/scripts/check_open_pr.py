#!/usr/bin/env python3
"""Profile adapter: report whether an improvement PR is already open for a skill.

`open_skill_pr.py --check-only` exits 3 when a PR is open, which a shell loop wants
but a faire-agent script op reads as failure. This wrapper runs the same check and
always exits 0 with one JSON object, so the profile can guard later ops with
`when: "{{ not check_open_pr.already_open }}"`.

With --plan from the weekly low-acceptance sweep (`"signal": "rejected"`), a skill whose
SKILL.md sets `always_review: true` is reported as `skip`: it reviews every PR, so a low
rate alone must not rewrite it. The sweep reads `always_review` from shared-eng and from
`<repo>/.agents/skills/<skill>/SKILL.md` in each repo a skill posted in; this check runs in
the skill's own checkout, so it also covers module skills nested deeper than that.

Stdout: {"already_open": bool, "skip": bool, "skip_reason": str|null, "pr_url": str|null, "owner": str, "skill_dir": str,
"carried": [comment URLs the open PR covers], "carried_rejected": [those of them that were
rejected rather than downvoted], "updatable": bool}
"""

from __future__ import annotations

import argparse
import contextlib
import io
import json
import sys
from pathlib import Path

import open_skill_pr
from skill_frontmatter import load_frontmatter, review_field


def weekly_skip_reason(plan_path: Path | None, skill_md: Path) -> str | None:
    """Why the weekly sweep must leave this skill alone, or None."""
    if plan_path is None:
        return None
    plan = json.loads(plan_path.read_text(encoding="utf-8"))
    if plan.get("signal") != "rejected":
        return None
    meta = load_frontmatter(skill_md)
    if meta and review_field(meta, "always_review") is True:
        return "always_review skill: left to the nightly thumbs-down sweep"
    return None


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(add_help=False)
    ap.add_argument("--plan", type=Path)
    known, rest = ap.parse_known_args(argv if argv is not None else sys.argv[1:])
    out = io.StringIO()
    err = io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        try:
            rc = open_skill_pr.main([*rest, "--check-only"])
        except SystemExit as exc:
            rc = exc.code if isinstance(exc.code, int) else 1
            if isinstance(exc.code, str):
                err.write(exc.code)
    if rc not in (0, 3):
        details = "\n".join(
            s for s in (err.getvalue().strip(), out.getvalue().strip()) if s
        )
        sys.exit(f"open_skill_pr --check-only failed ({rc}):\n{details}")
    report = json.loads(out.getvalue().strip().splitlines()[-1])
    skip_reason = weekly_skip_reason(
        known.plan, Path(report["owner"]) / report["skill_dir"] / "SKILL.md"
    )
    print(
        json.dumps(
            {
                "already_open": report["outcome"] == "already_open",
                "skip": skip_reason is not None,
                "skip_reason": skip_reason,
                "pr_url": report.get("pr_url"),
                "owner": report["owner"],
                "skill_dir": report["skill_dir"],
                "carried": report.get("carried", []),
                "carried_rejected": report.get("carried_rejected", []),
                "updatable": report.get("updatable", False),
            }
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
