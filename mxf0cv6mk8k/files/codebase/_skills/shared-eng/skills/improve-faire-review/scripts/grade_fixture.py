#!/usr/bin/env python3
r"""Seed a frozen finding and run grade_finding only.

Full SHA-mode eval cannot prove a grader edit when perform_reviews does not
re-emit the noise. This helper writes the fixture into
dedup/surviving_findings.json, builds a four-op profile (resolve_target_id →
prepare_grading_inputs → grade_finding → merge_grading_verdicts), and A/Bs
prompt refs without spending a reviewer pass.

Examples:
    python3 skills/improve-faire-review/scripts/grade_fixture.py \
        --repo backend \
        --commit-sha d1c3f977e830f4c3d36a9340f5c93873bed799e0 \
        --base-sha 7729bd776ecd0cec3067a825c58bdb85c349c7de \
        --finding fixture.json \
        --prompt-ref main \
        --prompt-ref new=quinn.cursor.grader-unverified-engine-claims-64b7 \
        --dry-run

    python3 skills/improve-faire-review/scripts/grade_fixture.py \
        --repo backend \
        --commit-sha d1c3f977e830f4c3d36a9340f5c93873bed799e0 \
        --base-sha 7729bd776ecd0cec3067a825c58bdb85c349c7de \
        --comment-url https://github.com/Faire/backend/pull/299636#discussion_r4048153284 \
        --runs 3 \
        --prompt-ref main \
        --prompt-ref new=quinn.cursor.grader-unverified-engine-claims-64b7
"""
from __future__ import annotations

import argparse
import copy
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any

import yaml
from resolve_comment import (
    _clean_body,
    _gh_json,
    _parse_url,
    _resolve_to_finding,
)

_FULL_SHA_RE = re.compile(r"^[0-9a-f]{40}$")
_ORCHESTRATOR_REL = Path("faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml")
_FOUR_OPS = (
    "resolve_target_id",
    "prepare_grading_inputs",
    "grade_finding",
    "merge_grading_verdicts",
)
SHORT_SHA_LEN = 12
DEFAULT_CONFIDENCE = 0.75
DEFAULT_SEVERITY = 0.6


class _LiteralStr(str):
    __slots__ = ()


def _literal_representer(dumper: yaml.Dumper, data: _LiteralStr) -> yaml.Node:
    text = data if data.endswith("\n") else data + "\n"
    return dumper.represent_scalar("tag:yaml.org,2002:str", text, style="|")


yaml.add_representer(_LiteralStr, _literal_representer)


def _eprint(*args: object) -> None:
    print(*args, file=sys.stderr)


def shared_eng_root(override: Path | None = None) -> Path:
    if override is not None:
        return override.resolve()
    script_dir = Path(__file__).resolve().parent
    candidate = script_dir.parent.parent.parent
    if (candidate / _ORCHESTRATOR_REL).is_file():
        return candidate
    proc = subprocess.run(
        ["git", "-C", str(script_dir), "rev-parse", "--show-toplevel"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode == 0 and proc.stdout.strip():
        return Path(proc.stdout.strip())
    return candidate


def primary_checkout_root(repo: Path) -> Path:
    proc = subprocess.run(
        ["git", "-C", str(repo), "rev-parse", "--git-common-dir"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0 or not proc.stdout.strip():
        return repo.resolve()
    common = Path(proc.stdout.strip())
    if not common.is_absolute():
        common = (repo / common).resolve()
    else:
        common = common.resolve()
    return common.parent


def default_source_repo_dir(shared_eng: Path, repo: str) -> Path:
    env = os.environ.get("TARGET_REPO_DIR")
    if env:
        return Path(env)
    return primary_checkout_root(shared_eng).parent / repo


def find_faire_agent() -> Path | None:
    env = os.environ.get("FAIRE_AGENT", "").strip()
    candidates: list[Path] = []
    if env:
        candidates.append(Path(env))
    which = shutil.which("faire-agent")
    if which:
        candidates.append(Path(which))
    home = Path.home()
    candidates.extend(
        [
            home / ".local/bin/faire-agent/faire-agent",
            home / ".local/bin/faire-agent",
            Path("/opt/faire-agent/faire-agent"),
            Path("/tmp/faire-agent/faire-agent/faire-agent"),
        ]
    )
    seen: set[Path] = set()
    for cand in candidates:
        try:
            resolved = cand.resolve()
        except OSError:
            continue
        if resolved in seen:
            continue
        seen.add(resolved)
        if resolved.is_file() and os.access(resolved, os.X_OK):
            return resolved
    return None


def check_prerequisites(
    *,
    shared_eng: Path,
    require_eval: bool,
) -> list[tuple[str, bool, str]]:
    rows: list[tuple[str, bool, str]] = []
    gh = shutil.which("gh")
    rows.append(("gh", bool(gh), gh or "not on PATH"))
    git = shutil.which("git")
    rows.append(("git", bool(git), git or "not on PATH"))
    profile = shared_eng / _ORCHESTRATOR_REL
    rows.append(("orchestrator profile", profile.is_file(), str(profile)))
    agent = find_faire_agent()
    rows.append(
        (
            "faire-agent",
            agent is not None,
            str(agent) if agent else "not found (set FAIRE_AGENT)",
        )
    )
    anthropic_key = os.environ.get("ANTHROPIC_API_KEY", "").strip()
    rows.append(
        (
            "ANTHROPIC_API_KEY",
            bool(anthropic_key),
            (
                "set"
                if anthropic_key
                else "unset — grading cannot start; dry-run still works"
            ),
        )
    )
    for name, ok, detail in rows:
        mark = "ok" if ok else "MISSING"
        _eprint(f"  [{mark}] {name}: {detail}")
    if require_eval:
        failed = [name for name, ok, _ in rows if not ok]
        if failed:
            sys.exit(
                "ERROR: prerequisites failed: "
                + ", ".join(failed)
                + "\n       Grading needs ANTHROPIC_API_KEY. Dry-run with "
                "--dry-run to print the plan without API calls."
            )
    return rows


def parse_prompt_ref(raw: str) -> tuple[str, str]:
    if "=" in raw:
        label, _, ref = raw.partition("=")
        label = label.strip()
        ref = ref.strip()
        if not label or not ref:
            sys.exit(f"ERROR: --prompt-ref must be REF or LABEL=REF, got {raw!r}")
        return label, ref
    ref = raw.strip()
    if not ref:
        sys.exit("ERROR: empty --prompt-ref")
    return Path(ref).name, ref


def parse_line_range(value: Any) -> list[int]:
    if isinstance(value, str):
        parts = [p.strip() for p in value.split(",")]
        if len(parts) != 2:
            sys.exit(f"ERROR: line_range must be START,END — got {value!r}")
        try:
            start, end = int(parts[0]), int(parts[1])
        except ValueError:
            sys.exit(f"ERROR: line_range must be two integers — got {value!r}")
        return [start, end]
    if (
        isinstance(value, list)
        and len(value) == 2
        and isinstance(value[0], int)
        and isinstance(value[1], int)
        and not isinstance(value[0], bool)
        and not isinstance(value[1], bool)
    ):
        return [value[0], value[1]]
    sys.exit(f"ERROR: line_range must be [start, end] — got {value!r}")


def load_finding_json(path: Path) -> dict[str, Any]:
    try:
        payload = json.loads(path.read_text())
    except (OSError, json.JSONDecodeError) as exc:
        sys.exit(f"ERROR: could not read finding JSON {path}: {exc}")
    if not isinstance(payload, dict):
        sys.exit(f"ERROR: finding JSON root must be an object: {path}")
    return finding_from_payload(payload, source=str(path))


def finding_from_payload(payload: dict[str, Any], *, source: str) -> dict[str, Any]:
    text = payload.get("text") or payload.get("description") or ""
    if not isinstance(text, str) or not text.strip():
        sys.exit("ERROR: finding needs `text` (or `description`).")
    file_path = payload.get("file_path") or payload.get("path") or ""
    if not isinstance(file_path, str) or not file_path:
        sys.exit("ERROR: finding needs `file_path`.")
    if "line_range" in payload:
        line_range = parse_line_range(payload["line_range"])
    elif payload.get("line") is not None:
        line = payload["line"]
        if not isinstance(line, int) or isinstance(line, bool):
            sys.exit("ERROR: finding `line` must be an int.")
        line_range = [line, line]
    else:
        sys.exit("ERROR: finding needs `line_range` or `line`.")
    finding = {
        "id": str(payload.get("id") or "fixture-0"),
        "skill_id": str(payload.get("skill_id") or "fixture"),
        "triggered_by": payload.get("triggered_by") or ["fixture"],
        "file_path": file_path,
        "line_range": line_range,
        "description": text.strip(),
        "confidence": payload.get("confidence", DEFAULT_CONFIDENCE),
        "severity": payload.get("severity", DEFAULT_SEVERITY),
        "source": source,
    }
    debug_reason = payload.get("debug_reason")
    if isinstance(debug_reason, str) and debug_reason.strip():
        finding["debug_reason"] = debug_reason.strip()
    return finding


def finding_from_comment_url(url: str) -> dict[str, Any]:
    owner, repo, _, comment_id = _parse_url(url)
    comment = _gh_json(["api", f"repos/{owner}/{repo}/pulls/comments/{comment_id}"])
    comment, followed = _resolve_to_finding(owner, repo, comment)
    line = comment.get("line") or comment.get("original_line")
    if line is None:
        sys.exit(f"ERROR: comment {url} has no line number.")
    text = _clean_body(comment.get("body", ""))
    if not text:
        sys.exit(f"ERROR: comment {url} has an empty body after cleaning.")
    path = comment.get("path") or ""
    if not path:
        sys.exit(f"ERROR: comment {url} has no file path.")
    finding = finding_from_payload(
        {
            "id": f"discussion_r{comment_id}",
            "skill_id": "fixture",
            "file_path": path,
            "line": int(line),
            "text": text,
        },
        source=url,
    )
    if followed:
        _eprint(f"NOTE: followed reply chain to the original finding for {url}")
    return finding


def short12(commit_sha: str) -> str:
    return commit_sha[:SHORT_SHA_LEN]


def artifact_dir(target: Path, repo: str, commit_sha: str) -> Path:
    return (
        target
        / ".stored_answers"
        / "code-review-orchestrator"
        / f"{repo}_sha_{short12(commit_sha)}"
    )


def seed_fixture(
    artifact: Path,
    finding: dict[str, Any],
    *,
    pr_diff: str | None,
) -> None:
    for leftover in ("grading", "dedup"):
        path = artifact / leftover
        if path.exists():
            shutil.rmtree(path)
    dedup = artifact / "dedup"
    grading = artifact / "grading" / "verdicts"
    dedup.mkdir(parents=True, exist_ok=True)
    grading.mkdir(parents=True, exist_ok=True)
    seeded = {k: v for k, v in finding.items() if k != "source"}
    (dedup / "surviving_findings.json").write_text(
        json.dumps({"findings": [seeded]}, indent=2, ensure_ascii=False) + "\n"
    )
    (dedup / "filtered_findings.json").write_text(
        json.dumps({"findings": []}, indent=2) + "\n"
    )
    if pr_diff is not None:
        (artifact / "pr.diff").write_text(pr_diff)


def git_diff(repo: Path, base_sha: str, commit_sha: str) -> str:
    proc = subprocess.run(
        ["git", "-C", str(repo), "diff", f"{base_sha}...{commit_sha}"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        _eprint(f"WARNING: git diff failed: {proc.stderr.strip()}")
        return ""
    return proc.stdout


def _git(repo: Path, *args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", "-C", str(repo), *args],
        capture_output=True,
        text=True,
        check=False,
    )


def ensure_commit(repo: Path, sha: str) -> None:
    if _git(repo, "cat-file", "-e", f"{sha}^{{commit}}").returncode == 0:
        return
    fetched = _git(repo, "fetch", "--quiet", "origin", sha)
    if fetched.returncode != 0:
        sys.exit(
            f"ERROR: {sha} is not in {repo} and `git fetch origin {sha}` failed.\n"
            f"{fetched.stderr.strip()}"
        )


def ensure_throwaway_checkout(
    source_repo: Path,
    dest: Path,
    commit_sha: str,
) -> Path:
    ensure_commit(source_repo, commit_sha)
    git_file = dest / ".git"
    if dest.exists() and (git_file.is_file() or git_file.is_dir()):
        checkout = _git(dest, "checkout", "--quiet", "--detach", commit_sha)
        if checkout.returncode != 0:
            sys.exit(
                f"ERROR: could not detach {dest} at {commit_sha}:\n"
                f"{checkout.stderr.strip()}"
            )
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    proc = subprocess.run(
        [
            "git",
            "-C",
            str(source_repo),
            "worktree",
            "add",
            "--detach",
            str(dest),
            commit_sha,
        ],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        sys.exit(
            f"ERROR: git worktree add {dest} failed:\n{proc.stderr.strip() or proc.stdout}"
        )
    return dest


def remove_throwaway_checkout(source_repo: Path, dest: Path) -> None:
    proc = subprocess.run(
        ["git", "-C", str(source_repo), "worktree", "remove", "--force", str(dest)],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        _eprint(f"WARNING: could not remove worktree {dest}: {proc.stderr.strip()}")


def git_show_file(repo: Path, ref: str, relpath: Path) -> str:
    spec = f"{ref}:{relpath.as_posix()}"
    proc = _git(repo, "show", spec)
    if proc.returncode == 0:
        return proc.stdout
    origin_spec = f"origin/{ref}:{relpath.as_posix()}"
    origin = _git(repo, "show", origin_spec)
    if origin.returncode == 0:
        return origin.stdout
    fetched = _git(repo, "fetch", "--quiet", "origin", ref)
    if fetched.returncode == 0:
        retry = _git(repo, "show", spec)
        if retry.returncode == 0:
            return retry.stdout
        retry_origin = _git(repo, "show", origin_spec)
        if retry_origin.returncode == 0:
            return retry_origin.stdout
    sys.exit(
        f"ERROR: could not read {relpath} from ref {ref!r}.\n"
        f"{proc.stderr.strip() or origin.stderr.strip()}"
    )


def _literalize(value: Any) -> Any:
    if isinstance(value, dict):
        return {k: _literalize(v) for k, v in value.items()}
    if isinstance(value, list):
        return [_literalize(v) for v in value]
    if isinstance(value, str) and "\n" in value:
        return _LiteralStr(value)
    return value


def dump_profile_yaml(profile: dict[str, Any]) -> str:
    return yaml.dump(
        _literalize(profile),
        Dumper=yaml.Dumper,
        sort_keys=False,
        allow_unicode=True,
        width=1000,
        default_flow_style=False,
    )


def extract_four_op_profile(
    source: dict[str, Any],
    *,
    scripts_root: Path,
) -> dict[str, Any]:
    operations = source.get("operations")
    if not isinstance(operations, dict):
        sys.exit("ERROR: orchestrator yaml has no operations map.")
    new_ops: dict[str, Any] = {}
    for name in _FOUR_OPS:
        if name not in operations:
            sys.exit(f"ERROR: orchestrator yaml is missing operation {name}.")
        op = copy.deepcopy(operations[name])
        if name == "prepare_grading_inputs":
            op["depends_on"] = ["resolve_target_id"]
        elif "depends_on" in op:
            # execute-profile rejects a dependency on an undefined op, even an
            # optional one (`name?`), so drop every dependency outside the slice.
            op["depends_on"] = [
                d for d in op["depends_on"] if d.rstrip("?") in _FOUR_OPS
            ]
        if "when" in op:
            op["when"] = "{{ commit_sha is not none }}"
        script = op.get("script")
        if isinstance(script, str) and not Path(script).is_absolute():
            op["script"] = str((scripts_root / script).resolve())
        new_ops[name] = op
    profile = {
        "name": "Grade Fixture",
        "agent_name": "grade_fixture",
        "description": (
            "Grading-only fixture: seed dedup/surviving_findings.json and run "
            "resolve_target_id → prepare_grading_inputs → grade_finding → "
            "merge_grading_verdicts. Not the full code-review orchestrator."
        ),
        "author": source.get("author") or "quinn.budan@faire.com",
        "tags": ["eval", "grading", "fixture"],
        "client_type": source.get("client_type") or "claude",
        "input_schema": copy.deepcopy(source.get("input_schema")),
        "defaults": copy.deepcopy(source.get("defaults")),
        "operations": new_ops,
    }
    # Keep the orchestrator's own Cursor key variable on the derived profile.
    if source.get("cursor_api_key_env_var"):
        profile["cursor_api_key_env_var"] = source["cursor_api_key_env_var"]
    return profile


def write_profile(
    shared_eng: Path,
    label: str,
    ref: str,
) -> Path:
    raw = git_show_file(shared_eng, ref, _ORCHESTRATOR_REL)
    try:
        source = yaml.safe_load(raw)
    except yaml.YAMLError as exc:
        sys.exit(f"ERROR: orchestrator yaml from {ref} is not valid YAML: {exc}")
    if not isinstance(source, dict):
        sys.exit(f"ERROR: orchestrator yaml from {ref} is not a mapping.")
    scripts_root = (shared_eng / _ORCHESTRATOR_REL).parent
    profile = extract_four_op_profile(source, scripts_root=scripts_root)
    out_dir = shared_eng / ".local" / "improve-faire-review" / "profiles"
    out_dir.mkdir(parents=True, exist_ok=True)
    safe = re.sub(r"[^a-zA-Z0-9._-]+", "-", label)
    path = out_dir / f"grade_fixture_{safe}.yaml"
    path.write_text(dump_profile_yaml(profile))
    return path


def execute_profile_argv(
    *,
    agent: Path,
    profile: Path,
    working_dir: Path,
    output: Path,
    repo: str,
    commit_sha: str,
    base_sha: str,
    model: str,
    timeout: str,
) -> list[str]:
    return [
        str(agent),
        "execute-profile",
        str(profile),
        "--working-dir",
        str(working_dir),
        "--output",
        str(output),
        "--model",
        model,
        "--timeout",
        timeout,
        "--max-timeout",
        timeout,
        "--template-var",
        f"repo={repo}",
        "--template-var",
        f"commit_sha={commit_sha}",
        "--template-var",
        f"base_sha={base_sha}",
        "--template-var",
        "mode=local",
    ]


def read_verdict(artifact: Path) -> tuple[str, str]:
    verdict_path = artifact / "grading" / "verdicts" / "0.json"
    if verdict_path.is_file():
        try:
            payload = json.loads(verdict_path.read_text())
        except (OSError, json.JSONDecodeError):
            payload = None
        if isinstance(payload, dict) and "accept" in payload:
            accept = payload.get("accept")
            reason = str(payload.get("grader_reason") or "")
            if accept is True:
                return "true", reason
            if accept is False:
                return "false", reason
            return str(accept), reason
    surviving = artifact / "grading" / "surviving_findings.json"
    filtered = artifact / "grading" / "filtered_findings.json"
    if surviving.is_file():
        try:
            payload = json.loads(surviving.read_text())
        except (OSError, json.JSONDecodeError):
            payload = None
        findings = payload.get("findings") if isinstance(payload, dict) else None
        if isinstance(findings, list) and findings:
            first = findings[0] if isinstance(findings[0], dict) else {}
            return "true", str(first.get("grader_reason") or "")
    if filtered.is_file():
        try:
            payload = json.loads(filtered.read_text())
        except (OSError, json.JSONDecodeError):
            payload = None
        findings = payload.get("findings") if isinstance(payload, dict) else None
        if isinstance(findings, list):
            for item in findings:
                if (
                    isinstance(item, dict)
                    and item.get("grading_outcome") == "filtered_grader"
                ):
                    return "false", str(item.get("grader_reason") or "")
    return "missing", "no verdict file"


def format_table(rows: list[dict[str, str]]) -> str:
    headers = ("side", "run", "accept", "grader_reason")
    widths = {h: len(h) for h in headers}
    clipped: list[dict[str, str]] = []
    for row in rows:
        reason = " ".join((row.get("grader_reason") or "").split())
        if len(reason) > 120:
            reason = reason[:117] + "..."
        item = {
            "side": row.get("side") or "",
            "run": row.get("run") or "",
            "accept": row.get("accept") or "",
            "grader_reason": reason,
        }
        clipped.append(item)
        for h in headers:
            widths[h] = max(widths[h], len(item[h]))

    def fmt(row: dict[str, str]) -> str:
        return "  ".join(row[h].ljust(widths[h]) for h in headers)

    header = {h: h for h in headers}
    rule = {h: "-" * widths[h] for h in headers}
    lines = [fmt(header), fmt(rule)]
    lines.extend(fmt(row) for row in clipped)
    return "\n".join(lines)


def summarize_sides(rows: list[dict[str, str]]) -> str:
    lines: list[str] = []
    by_side: dict[str, list[str]] = {}
    for row in rows:
        by_side.setdefault(row["side"], []).append(row["accept"])
    for side, accepts in by_side.items():
        true_n = sum(1 for a in accepts if a == "true")
        false_n = sum(1 for a in accepts if a == "false")
        missing_n = len(accepts) - true_n - false_n
        lines.append(
            f"{side}: accept true={true_n}/{len(accepts)}  false={false_n}  "
            f"missing={missing_n}"
        )
    return "\n".join(lines)


def run_one(
    *,
    agent: Path,
    profile: Path,
    working_dir: Path,
    artifact: Path,
    repo: str,
    commit_sha: str,
    base_sha: str,
    model: str,
    timeout: str,
    finding: dict[str, Any],
    pr_diff: str,
) -> dict[str, str]:
    seed_fixture(artifact, finding, pr_diff=pr_diff)
    output = artifact / "operations.json"
    argv = execute_profile_argv(
        agent=agent,
        profile=profile,
        working_dir=working_dir,
        output=output,
        repo=repo,
        commit_sha=commit_sha,
        base_sha=base_sha,
        model=model,
        timeout=timeout,
    )
    _eprint(" ".join(argv))
    proc = subprocess.run(argv, check=False)
    if proc.returncode != 0:
        return {
            "accept": "error",
            "grader_reason": f"execute-profile exited {proc.returncode}",
        }
    accept, reason = read_verdict(artifact)
    return {"accept": accept, "grader_reason": reason}


def build_arg_parser() -> argparse.ArgumentParser:
    ap = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    ap.add_argument(
        "--repo", default="backend", help="Repo short name (default: backend)."
    )
    ap.add_argument(
        "--commit-sha", required=True, help="Frozen head SHA (full 40-char hex)."
    )
    ap.add_argument(
        "--base-sha", required=True, help="Frozen base SHA (full 40-char hex)."
    )
    ap.add_argument(
        "--finding",
        default=None,
        help="Fixture JSON with text, file_path, line_range.",
    )
    ap.add_argument(
        "--comment-url",
        default=None,
        help="GitHub #discussion_r URL to derive the fixture from.",
    )
    ap.add_argument(
        "--prompt-ref",
        action="append",
        default=[],
        help="Git ref whose grade_finding prompt to use (LABEL=REF or REF). Repeat for A/B.",
    )
    ap.add_argument(
        "--runs", type=int, default=3, help="Runs per --prompt-ref (default: 3)."
    )
    ap.add_argument(
        "--dry-run",
        action="store_true",
        help="Print the plan and generated profile; do not call the model.",
    )
    ap.add_argument(
        "--model", default="claude-haiku-5-5", help="Model for grade_finding."
    )
    ap.add_argument(
        "--timeout", default="15m", help="faire-agent bash timeout (default: 15m)."
    )
    ap.add_argument(
        "--repo-dir",
        default=None,
        help="Source checkout of --repo (not the throwaway).",
    )
    ap.add_argument(
        "--shared-eng",
        default=None,
        help="shared-eng checkout with orchestrator scripts.",
    )
    ap.add_argument(
        "--work-dir",
        default=None,
        help="Throwaway detached checkout of commit_sha (created if missing).",
    )
    ap.add_argument(
        "--keep-worktree",
        action="store_true",
        help="Leave the throwaway checkout in place after the run.",
    )
    return ap


def resolve_finding(args: argparse.Namespace) -> dict[str, Any]:
    if args.finding and args.comment_url:
        sys.exit("ERROR: pass either --finding or --comment-url, not both.")
    if args.finding:
        return load_finding_json(Path(args.finding))
    if args.comment_url:
        return finding_from_comment_url(args.comment_url)
    sys.exit("ERROR: need --finding JSON or --comment-url.")


def main(argv: list[str] | None = None) -> None:
    args = build_arg_parser().parse_args(argv)
    if args.runs < 1:
        sys.exit("ERROR: --runs must be >= 1")
    if not _FULL_SHA_RE.match(args.commit_sha) or not _FULL_SHA_RE.match(args.base_sha):
        sys.exit("ERROR: --commit-sha and --base-sha must be full 40-char hex SHAs.")

    shared_eng = shared_eng_root(Path(args.shared_eng) if args.shared_eng else None)
    dry_run = bool(args.dry_run)
    _eprint("== prerequisites ==")
    check_prerequisites(shared_eng=shared_eng, require_eval=not dry_run)

    _eprint("\n== fixture ==")
    finding = resolve_finding(args)
    _eprint(f"  file_path: {finding['file_path']}")
    _eprint(f"  line_range: {finding['line_range']}")
    _eprint(f"  source: {finding.get('source', '')}")
    preview = " ".join(finding["description"].split())
    _eprint(f"  text: {preview[:220]}")

    refs = [parse_prompt_ref(raw) for raw in args.prompt_ref] or [("current", "HEAD")]
    source_repo = (
        Path(args.repo_dir)
        if args.repo_dir
        else default_source_repo_dir(shared_eng, args.repo)
    )
    work_dir = (
        Path(args.work_dir)
        if args.work_dir
        else (
            shared_eng
            / ".local"
            / "improve-faire-review"
            / "worktrees"
            / f"{args.repo}_{short12(args.commit_sha)}"
        )
    )

    profiles: dict[str, Path] = {}
    _eprint("\n== profiles ==")
    for label, ref in refs:
        path = write_profile(shared_eng, label, ref)
        profiles[label] = path
        _eprint(f"  {label}: ref={ref}  profile={path}")

    agent = find_faire_agent()
    planned: list[str] = []
    for label, _ref in refs:
        for index in range(1, args.runs + 1):
            output = (
                work_dir
                / ".stored_answers"
                / "code-review-orchestrator"
                / f"{args.repo}_sha_{short12(args.commit_sha)}"
                / "operations.json"
            )
            argv_run = execute_profile_argv(
                agent=agent or Path("faire-agent"),
                profile=profiles[label],
                working_dir=work_dir,
                output=output,
                repo=args.repo,
                commit_sha=args.commit_sha,
                base_sha=args.base_sha,
                model=args.model,
                timeout=args.timeout,
            )
            planned.append(f"# {label} run {index}\n" + " ".join(argv_run))

    if dry_run:
        print(
            json.dumps(
                {
                    "repo": args.repo,
                    "commit_sha": args.commit_sha,
                    "base_sha": args.base_sha,
                    "source_repo": str(source_repo),
                    "work_dir": str(work_dir),
                    "finding": {
                        "file_path": finding["file_path"],
                        "line_range": finding["line_range"],
                        "id": finding["id"],
                        "source": finding.get("source"),
                    },
                    "prompt_refs": [
                        {"label": label, "ref": ref} for label, ref in refs
                    ],
                    "profiles": {label: str(path) for label, path in profiles.items()},
                    "runs": args.runs,
                    "model": args.model,
                },
                indent=2,
                ensure_ascii=False,
            )
        )
        print()
        print("would run:")
        print("\n\n".join(planned))
        return

    if not source_repo.is_dir():
        sys.exit(
            f"ERROR: source checkout not found at {source_repo}. "
            "Pass --repo-dir or set TARGET_REPO_DIR."
        )

    created = not (work_dir / ".git").exists()
    _eprint(f"\n== throwaway checkout at {args.commit_sha[:12]} ==")
    ensure_throwaway_checkout(source_repo, work_dir, args.commit_sha)
    cited = work_dir / finding["file_path"]
    if not cited.is_file():
        _eprint(f"WARNING: cited file missing at checkout: {cited}")
    pr_diff = git_diff(work_dir, args.base_sha, args.commit_sha)
    artifact = artifact_dir(work_dir, args.repo, args.commit_sha)
    artifact.mkdir(parents=True, exist_ok=True)
    assert agent is not None

    rows: list[dict[str, str]] = []
    try:
        for label, _ref in refs:
            for index in range(1, args.runs + 1):
                _eprint(f"\n-- {label} run {index}/{args.runs} --")
                result = run_one(
                    agent=agent,
                    profile=profiles[label],
                    working_dir=work_dir,
                    artifact=artifact,
                    repo=args.repo,
                    commit_sha=args.commit_sha,
                    base_sha=args.base_sha,
                    model=args.model,
                    timeout=args.timeout,
                    finding=finding,
                    pr_diff=pr_diff,
                )
                row = {
                    "side": label,
                    "run": str(index),
                    "accept": result["accept"],
                    "grader_reason": result["grader_reason"],
                }
                rows.append(row)
                _eprint(f"  accept={row['accept']}  {row['grader_reason']}")
    finally:
        if created and not args.keep_worktree:
            remove_throwaway_checkout(source_repo, work_dir)

    table = format_table(rows)
    print(table)
    print()
    print(summarize_sides(rows))


if __name__ == "__main__":
    main()
