#!/usr/bin/env python3
"""Render a monthly data-question report from a classified JSON + the manifest.

The agent never transcribes the user's words — it records, per data question, an
`idx` into the session's `human_prompts` array (from manifest.jsonl). This script
pulls those strings VERBATIM by index, guaranteeing the quoted question is
word-for-word what the user typed. Only prompts asked under data-agent-ask are
quoted (secrets redacted); other questions show the paraphrase alone.

Classified JSON schema (YYYY-MM_classified.json):
{
  "month": "2026-06",
  "partial_month": true,
  "sessions": [
    {
      "session_id": "<matches manifest session_id>",
      "date": "2026-06-23",
      "session_kind": "organic" | "noise" | "eval_harness",
      "session_about": "...",
      "data_questions": [ {"idx": 0, "paraphrase": "..."}, ... ],
      "data_question_why": "...",
      "decision_informed": "...",
      "outcome": "success" | "error" | "unknown" | "none"
    }
  ]
}
Sessions with an empty data_questions list render as one-line bullets.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any, Optional

sys.path.insert(0, str(Path(__file__).resolve().parent))
from index_session_logs import prompt_idx_valid, redact, shareable_prompt  # noqa: E402

OUTPUT_DIR = Path("/tmp/data-questions-extract-from-ai-logs")
NOT_CAPTURED = "_(not quoted: asked outside data-agent-ask)_"


def load_manifest(path: Path) -> dict[str, dict[str, Any]]:
    by_id: dict[str, dict[str, Any]] = {}
    with path.open(encoding="utf-8") as fh:
        for line in fh:
            if line.strip():
                row = json.loads(line)
                by_id[row["session_id"]] = row
    return by_id


def scrub(s: Any) -> str:
    return redact(str(s or ""))[0]


def verbatim(manifest_row: Optional[dict[str, Any]], idx: int) -> str:
    """Pull human_prompts[idx] verbatim if shareable; loud marker if missing (never silent)."""
    if manifest_row is None:
        return "⚠️ MISSING SESSION IN MANIFEST"
    if not prompt_idx_valid(manifest_row, idx):
        prompts = manifest_row.get("human_prompts") or []
        return f"⚠️ idx {idx} OUT OF RANGE (session has {len(prompts)} prompts)"
    q = shareable_prompt(manifest_row, idx)
    return NOT_CAPTURED if q is None else q


def render_brief(
    n: int, sess: dict[str, Any], manifest_row: Optional[dict[str, Any]]
) -> str:
    title = scrub(sess.get("session_about")).split(". ")[0][:90]
    lines = [f"### {n}. {sess.get('date', '')} — {title}"]
    dqs = sess.get("data_questions") or []
    lines.append("- **Asked (verbatim):**")
    for dq in dqs:
        q = verbatim(manifest_row, dq.get("idx")).replace("\n", " ").strip()
        lines.append(f"  > {q}")
    normalized = " · ".join(
        scrub(dq["paraphrase"]).strip() for dq in dqs if dq.get("paraphrase")
    )
    if normalized:
        lines.append(f"- **Data question (normalized):** {normalized}")
    if sess.get("session_about"):
        lines.append(f"- **What it was about:** {scrub(sess['session_about'])}")
    if sess.get("data_question_why"):
        lines.append(f"- **Why that data:** {scrub(sess['data_question_why'])}")
    if sess.get("decision_informed"):
        lines.append(f"- **Decision informed:** {scrub(sess['decision_informed'])}")
    lines.append(f"- **SQL outcome:** {sess.get('outcome', 'unknown')}")
    return "\n".join(lines)


def render(classified: dict[str, Any], manifest: dict[str, dict[str, Any]]) -> str:
    sessions = classified.get("sessions", [])
    with_q = [
        s
        for s in sessions
        if s.get("data_questions") and s.get("session_kind") != "eval_harness"
    ]
    without_q = [
        s
        for s in sessions
        if not s.get("data_questions") and s.get("session_kind") != "eval_harness"
    ]
    evals = [s for s in sessions if s.get("session_kind") == "eval_harness"]

    out: list[str] = []
    out.append(f"# Data question log — {classified.get('month', '')}\n")
    out.append(f"- **Generated at:** {classified.get('generated_at', '')}")
    out.append(f"- **Month covered:** {classified.get('month', '')}")
    out.append(
        f"- **Partial month:** {'yes' if classified.get('partial_month') else 'no'}"
    )
    out.append(
        f"- **Sessions:** {len(sessions) - len(evals)} organic, {len(evals)} eval harness"
    )
    out.append(f"- **Organic with a data question:** {len(with_q)}")
    dqs = [(s, dq) for s in with_q for dq in s.get("data_questions") or []]
    quoted = sum(
        1
        for s, dq in dqs
        if shareable_prompt(manifest.get(s["session_id"]), dq.get("idx")) is not None
    )
    out.append(
        f"- **Questions quoted (asked under data-agent-ask):** {quoted} of {len(dqs)}\n"
    )

    out.append("## Organic sessions with data questions\n")
    for i, sess in enumerate(with_q, 1):
        out.append(render_brief(i, sess, manifest.get(sess["session_id"])))
        out.append("")

    out.append("## Organic sessions without a data question\n")
    out.append(
        "_One-line bullets for noise; short blocks for substantive tooling sessions._\n"
    )
    for sess in without_q:
        about = scrub(sess.get("session_about")).replace("\n", " ")
        noise = " _(noise)_" if sess.get("session_kind") == "noise" else ""
        decision = scrub(sess.get("decision_informed"))
        tail = f" — decision: {decision}" if decision else ""
        out.append(f"- {sess.get('date', '')} — {about}{noise}{tail}")

    if evals:
        out.append("\n## Eval harness (data-agent-ask)\n")
        counts: dict[str, int] = {}
        for s in evals:
            q = scrub(
                (s.get("data_questions") or [{}])[0].get("paraphrase")
                or s.get("session_about")
            )
            counts[q] = counts.get(q, 0) + 1
        for q, c in sorted(counts.items(), key=lambda kv: -kv[1]):
            out.append(f"- ({c}x) {q}")

    return "\n".join(out) + "\n"


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument(
        "--month", required=True, help="YYYY-MM (used to locate files + header)"
    )
    ap.add_argument("--manifest", type=Path, default=OUTPUT_DIR / "manifest.jsonl")
    ap.add_argument(
        "--classified",
        type=Path,
        help="Defaults to <OUTPUT_DIR>/<month>_classified.json",
    )
    ap.add_argument("--out", type=Path, help="Defaults to <OUTPUT_DIR>/<month>.md")
    args = ap.parse_args()

    classified_path = args.classified or (OUTPUT_DIR / f"{args.month}_classified.json")
    out_path = args.out or (OUTPUT_DIR / f"{args.month}.md")

    manifest = load_manifest(args.manifest)
    classified = json.loads(classified_path.read_text(encoding="utf-8"))
    md = render(classified, manifest)
    out_path.write_text(md, encoding="utf-8")

    n_q = sum(
        1
        for s in classified.get("sessions", [])
        if s.get("data_questions") and s.get("session_kind") != "eval_harness"
    )
    warnings = md.count("⚠️")
    print(
        json.dumps(
            {
                "month": args.month,
                "out": str(out_path),
                "sessions": len(classified.get("sessions", [])),
                "with_data_question": n_q,
                "verbatim_warnings": warnings,
            },
            indent=2,
        )
    )
    return 1 if warnings else 0


if __name__ == "__main__":
    sys.exit(main())
