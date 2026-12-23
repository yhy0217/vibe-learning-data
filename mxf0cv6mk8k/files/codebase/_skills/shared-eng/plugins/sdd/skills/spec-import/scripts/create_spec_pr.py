#!/usr/bin/env python3

r"""Create a PR in Faire/project-docs with imported spec artifacts.

Uses the GitHub API (via ``gh api``) to create branches, commits, and PRs
entirely remotely — no local clone of project-docs is required.

Modes:
    --list-projects    List project directories in Faire/project-docs and exit.
    --validate         Validate an existing spec-import PR after creation.
    (default)          Create a PR with spec artifacts.

Usage:
    # List available projects
    python3 create_spec_pr.py --list-projects [--json]

    # Create a PR
    python3 create_spec_pr.py \\
        --spec-dir .specs/20260402-my-feature \\
        --spec-name "my-feature" \\
        --artifacts "prd.md, frd.md" \\
        --project "retailer-reorder-reminders" \\
        [--source sdd-product] \\
        [--format sdd-native] \\
        [--description "Reorder reminder system for retailers"] \\
        [--json]

    # Validate a PR after creation
    python3 create_spec_pr.py \\
        --validate \\
        --spec-dir .specs/20260402-my-feature \\
        --project "retailer-reorder-reminders" \\
        --artifacts "prd.md, frd.md" \\
        [--json]

Exit codes:
    0  Success (for --validate, means all checks passed)
    1  Error (details in stderr or JSON output)
"""

from __future__ import annotations

import argparse
import base64
import json
import re
import subprocess  # nosec B404
import sys
from pathlib import Path

GITHUB_REPO = "Faire/project-docs"
GITHUB_API_REPO = f"repos/{GITHUB_REPO}"


# ---------------------------------------------------------------------------
# GitHub API helpers
# ---------------------------------------------------------------------------


def _gh_api(
    endpoint: str,
    *,
    method: str = "GET",
    body: dict | None = None,
    jq: str | None = None,
) -> subprocess.CompletedProcess[str]:
    """Call the GitHub API via ``gh api``."""
    cmd = ["gh", "api", endpoint, "--method", method]
    if body is not None:
        cmd.extend(["--input", "-"])
    if jq:
        cmd.extend(["--jq", jq])

    input_data = json.dumps(body) if body else None
    return subprocess.run(  # nosec B603
        cmd,
        capture_output=True,
        text=True,
        check=False,
        input=input_data,
    )


def _fail(message: str, *, json_output: bool) -> None:
    """Print an error and exit."""
    if json_output:
        print(json.dumps({"error": message}))
    else:
        print(f"Error: {message}", file=sys.stderr)
    sys.exit(1)


# ---------------------------------------------------------------------------
# File collection
# ---------------------------------------------------------------------------


def _collect_spec_files(spec_dir: Path) -> list[tuple[str, str]]:
    """Return ``(relative_path, base64_content)`` pairs for every file in *spec_dir*.

    Walks recursively and excludes the ``.local/`` subtree.
    """
    files: list[tuple[str, str]] = []
    local_dir = spec_dir / ".local"

    for item in sorted(spec_dir.rglob("*")):
        if not item.is_file():
            continue
        if item == local_dir or local_dir in item.parents:
            continue

        rel_path = str(item.relative_to(spec_dir))
        content = item.read_bytes()
        encoded = base64.b64encode(content).decode("ascii")
        files.append((rel_path, encoded))

    return files


# ---------------------------------------------------------------------------
# --list-projects mode
# ---------------------------------------------------------------------------


def list_projects(*, json_output: bool) -> None:
    """List project directories under ``projects/`` in project-docs."""
    result = _gh_api(
        f"{GITHUB_API_REPO}/contents/projects",
        jq='[.[] | select(.type == "dir") | .name]',
    )
    if result.returncode != 0:
        _fail(
            f"Failed to list projects: {result.stderr.strip()}. "
            "Ensure `gh` is authenticated: run `gh auth login`.",
            json_output=json_output,
        )

    projects: list[str] = json.loads(result.stdout.strip())

    if json_output:
        print(json.dumps({"projects": projects}))
    else:
        for name in projects:
            print(name)


# ---------------------------------------------------------------------------
# Git Data API wrappers
# ---------------------------------------------------------------------------


def _get_default_branch_sha() -> tuple[str, str]:
    """Return ``(branch_name, commit_sha)`` for the default branch."""
    for branch in ("main", "master"):
        result = _gh_api(f"{GITHUB_API_REPO}/git/ref/heads/{branch}")
        if result.returncode == 0:
            data = json.loads(result.stdout)
            return branch, data["object"]["sha"]

    raise RuntimeError("Could not determine default branch (tried main, master)")


def _get_branch_sha(branch: str) -> str | None:
    """Return the HEAD SHA of *branch*, or ``None`` if it doesn't exist."""
    result = _gh_api(f"{GITHUB_API_REPO}/git/ref/heads/{branch}")
    if result.returncode != 0:
        return None
    data = json.loads(result.stdout)
    return data["object"]["sha"]


def _create_blob(content_b64: str) -> str:
    """Create a blob and return its SHA."""
    result = _gh_api(
        f"{GITHUB_API_REPO}/git/blobs",
        method="POST",
        body={"content": content_b64, "encoding": "base64"},
    )
    if result.returncode != 0:
        raise RuntimeError(f"Failed to create blob: {result.stderr.strip()}")
    return json.loads(result.stdout)["sha"]


def _get_commit_tree_sha(commit_sha: str) -> str:
    """Get the tree SHA from a commit."""
    result = _gh_api(f"{GITHUB_API_REPO}/git/commits/{commit_sha}")
    if result.returncode != 0:
        raise RuntimeError(f"Failed to get commit: {result.stderr.strip()}")
    return json.loads(result.stdout)["tree"]["sha"]


def _create_tree(
    base_tree_sha: str,
    files: list[tuple[str, str]],
    path_prefix: str,
) -> str:
    """Create a tree with *files* under *path_prefix*. Returns tree SHA."""
    tree_entries = []
    for rel_path, blob_sha in files:
        tree_entries.append(
            {
                "path": f"{path_prefix}/{rel_path}",
                "mode": "100644",
                "type": "blob",
                "sha": blob_sha,
            }
        )

    result = _gh_api(
        f"{GITHUB_API_REPO}/git/trees",
        method="POST",
        body={"base_tree": base_tree_sha, "tree": tree_entries},
    )
    if result.returncode != 0:
        raise RuntimeError(f"Failed to create tree: {result.stderr.strip()}")
    return json.loads(result.stdout)["sha"]


def _create_commit(tree_sha: str, parent_sha: str, message: str) -> str:
    """Create a commit and return its SHA."""
    result = _gh_api(
        f"{GITHUB_API_REPO}/git/commits",
        method="POST",
        body={
            "message": message,
            "tree": tree_sha,
            "parents": [parent_sha],
        },
    )
    if result.returncode != 0:
        raise RuntimeError(f"Failed to create commit: {result.stderr.strip()}")
    return json.loads(result.stdout)["sha"]


def _create_or_update_ref(branch: str, commit_sha: str, *, exists: bool) -> None:
    """Create or update a branch ref to point at *commit_sha*."""
    if exists:
        result = _gh_api(
            f"{GITHUB_API_REPO}/git/refs/heads/{branch}",
            method="PATCH",
            body={"sha": commit_sha},
        )
    else:
        result = _gh_api(
            f"{GITHUB_API_REPO}/git/refs",
            method="POST",
            body={"ref": f"refs/heads/{branch}", "sha": commit_sha},
        )

    if result.returncode != 0:
        action = "update" if exists else "create"
        raise RuntimeError(
            f"Failed to {action} branch {branch}: {result.stderr.strip()}"
        )


def _find_existing_pr(branch: str) -> str | None:
    """Return the URL of an open PR for *branch*, or ``None``."""
    _, pr_data = _find_existing_pr_data(branch)
    return pr_data["html_url"] if pr_data else None


def _find_existing_pr_data(branch: str) -> tuple[int | None, dict | None]:
    """Return ``(pr_number, pr_dict)`` for the first open PR on *branch*."""
    owner = GITHUB_REPO.split("/")[0]
    result = _gh_api(
        f"{GITHUB_API_REPO}/pulls?head={owner}:{branch}&state=open",
    )
    if result.returncode != 0:
        return None, None
    prs = json.loads(result.stdout)
    if prs:
        return prs[0]["number"], prs[0]
    return None, None


def _create_pr(branch: str, base: str, title: str, body: str) -> str:
    """Create a PR and return its URL."""
    result = _gh_api(
        f"{GITHUB_API_REPO}/pulls",
        method="POST",
        body={
            "title": title,
            "body": body,
            "head": branch,
            "base": base,
        },
    )
    if result.returncode != 0:
        raise RuntimeError(f"Failed to create PR: {result.stderr.strip()}")
    return json.loads(result.stdout)["html_url"]


# ---------------------------------------------------------------------------
# PR body builder
# ---------------------------------------------------------------------------


def _build_pr_body(
    *,
    spec_name: str,
    description: str | None,
    artifacts_str: str,
    dest_rel: str,
    project_name: str,
    source: str | None,
    artifact_format: str | None,
) -> str:
    """Build the PR body markdown."""
    parts: list[str] = [
        "## Summary\n",
        f"Import spec artifacts for **{spec_name}** into the SDD pipeline.\n",
    ]

    if description:
        parts.append(f"{description}\n")

    parts.append("\n## What was done\n")

    for artifact in (a.strip() for a in artifacts_str.split(",")):
        parts.append(f"- **{artifact}** imported into `{dest_rel}`")

    parts.append(f"\n**Spec directory:** `{dest_rel}`")
    parts.append(f"**Project:** `{project_name}`\n")

    if source or artifact_format:
        parts.append("\n## Import details\n")
        if source:
            parts.append(f"- **Source:** {source}")
        if artifact_format:
            parts.append(f"- **Format:** {artifact_format}")

    parts.append(
        "\n## Recommended next steps\n"
        "\n"
        "### Before approving this PR\n"
        "\n"
        "1. **Review that imported artifacts match the source PRD**\n"
        "2. **Run `/spec-validate --deep`** — full quality check on all artifacts\n"
        "\n"
        "### After merging\n"
        "\n"
        "3. **Run `/spec-explore`** — ground the FRD in actual code\n"
        "4. **Run `/spec-draft frd`** — refine with code-grounded requirements\n"
        "5. **Run `/spec-continue`** — create the Engineering Design Doc\n"
        "\n"
        "---\n"
        "*Created by `/spec-import`.*"
    )

    return "\n".join(parts)


# ---------------------------------------------------------------------------
# Validation helpers
# ---------------------------------------------------------------------------

PRD_REQUIRED_HEADINGS = [
    "Opportunity",
    "Customer Problem",
    "Business Value",
    "Objectives",
    "Success Metrics",
    "Target Users",
    "Key Risks",
    "Constraints",
    "Dependencies",
]

FRD_REQUIRED_HEADINGS = [
    "Overview & Scope",
    "Actors & Roles",
    "Functional Requirements",
    "Edge Cases & Error Handling",
]

PR_REQUIRED_SECTIONS = ["Summary", "What was done", "Recommended next steps"]

REQUIRED_FRONTMATTER_KEYS = ["references", "last_modified_at"]

SPEC_JSON_REQUIRED_METADATA_KEYS = [
    "source",
    "format",
    "imported_at",
    "manifest_path",
    "artifacts",
]


def _fetch_file_content(path_in_repo: str, ref: str) -> str | None:
    """Fetch a file from the repo at *ref* and return decoded text, or ``None``."""
    result = _gh_api(f"{GITHUB_API_REPO}/contents/{path_in_repo}?ref={ref}")
    if result.returncode != 0:
        return None
    data = json.loads(result.stdout)
    if data.get("encoding") == "base64":
        return base64.b64decode(data["content"]).decode("utf-8", errors="replace")
    return data.get("content")


def _extract_h2_headings(markdown: str) -> list[str]:
    """Return all H2 heading texts from *markdown*."""
    return re.findall(r"^##\s+(.+)$", markdown, re.MULTILINE)


def _check_frontmatter_keys(markdown: str) -> tuple[list[str], list[str]]:
    """Check YAML frontmatter for required keys. Returns ``(found, missing)``."""
    fm_match = re.match(r"^---\s*\n(.*?)\n---", markdown, re.DOTALL)
    if not fm_match:
        return [], list(REQUIRED_FRONTMATTER_KEYS)
    fm_text = fm_match.group(1)
    found = [
        k
        for k in REQUIRED_FRONTMATTER_KEYS
        if re.search(rf"^{k}\s*:", fm_text, re.MULTILINE)
    ]
    missing = [k for k in REQUIRED_FRONTMATTER_KEYS if k not in found]
    return found, missing


def _check_headings(markdown: str, required: list[str]) -> tuple[list[str], list[str]]:
    """Check *markdown* for *required* H2 headings. Returns ``(found, missing)``."""
    actual = _extract_h2_headings(markdown)
    actual_lower = [h.strip().lower() for h in actual]
    found = [h for h in required if h.lower() in actual_lower]
    missing = [h for h in required if h.lower() not in actual_lower]
    return found, missing


def _validate_artifact_format(
    artifact: str,
    content: str,
    required_headings: list[str],
) -> dict:
    """Validate SDD structural requirements for a single artifact file."""
    fm_found, fm_missing = _check_frontmatter_keys(content)
    h_found, h_missing = _check_headings(content, required_headings)
    passed = not fm_missing and not h_missing
    return {
        "pass": passed,
        "frontmatter_keys": {"found": fm_found, "missing": fm_missing},
        "headings": {"found": h_found, "missing": h_missing},
    }


def validate_pr(args: argparse.Namespace) -> None:
    """Validate an existing spec-import PR against expected structure."""
    spec_dir = Path(args.spec_dir).resolve()
    spec_id = spec_dir.name
    project_name = args.project.strip()
    artifacts_list = [a.strip() for a in args.artifacts.strip().split(",")]
    json_output: bool = args.json_output

    branch_name = f"spec/{spec_id}"
    path_prefix = f"projects/{project_name}/.specs/{spec_id}"
    checks: dict[str, dict] = {}
    all_passed = True

    # --- 1. PR exists ---
    pr_number, pr_data = _find_existing_pr_data(branch_name)
    if pr_data:
        pr_url = pr_data["html_url"]
        checks["pr_exists"] = {"pass": True}
    else:
        pr_url = None
        checks["pr_exists"] = {
            "pass": False,
            "error": f"No open PR found on branch {branch_name}",
        }
        all_passed = False

    # --- 2. PR description sections ---
    if pr_data:
        body = pr_data.get("body") or ""
        actual_sections = _extract_h2_headings(body)
        actual_lower = [s.strip().lower() for s in actual_sections]
        sec_found = [s for s in PR_REQUIRED_SECTIONS if s.lower() in actual_lower]
        sec_missing = [s for s in PR_REQUIRED_SECTIONS if s.lower() not in actual_lower]
        checks["description_sections"] = {
            "pass": not sec_missing,
            "found": sec_found,
            "missing": sec_missing,
        }
        if sec_missing:
            all_passed = False
    else:
        checks["description_sections"] = {
            "pass": False,
            "error": "Skipped — no PR found",
        }
        all_passed = False

    # --- 3. PR description artifact mentions ---
    if pr_data:
        body = pr_data.get("body") or ""
        art_found = [a for a in artifacts_list if a in body]
        art_missing = [a for a in artifacts_list if a not in body]
        checks["description_artifacts"] = {
            "pass": not art_missing,
            "found": art_found,
            "missing": art_missing,
        }
        if art_missing:
            all_passed = False
    else:
        checks["description_artifacts"] = {
            "pass": False,
            "error": "Skipped — no PR found",
        }
        all_passed = False

    # --- 4. Branch files ---
    result = _gh_api(f"{GITHUB_API_REPO}/contents/{path_prefix}?ref={branch_name}")
    if result.returncode == 0:
        contents = json.loads(result.stdout)
        remote_names = []
        if isinstance(contents, list):
            remote_names = [item["name"] for item in contents]
        elif isinstance(contents, dict) and "name" in contents:
            remote_names = [contents["name"]]

        expected_files = list(artifacts_list) + ["spec.json"]
        bf_found = [f for f in expected_files if f in remote_names]
        bf_missing = [f for f in expected_files if f not in remote_names]
        unexpected = [f for f in remote_names if f.startswith(".local")]
        checks["branch_files"] = {
            "pass": not bf_missing and not unexpected,
            "found": bf_found,
            "missing": bf_missing,
            "unexpected": unexpected,
        }
        if bf_missing or unexpected:
            all_passed = False
    else:
        checks["branch_files"] = {
            "pass": False,
            "error": f"Failed to list {path_prefix} on branch {branch_name}: {result.stderr.strip()}",
        }
        all_passed = False

    # --- 5. PRD format ---
    if "prd.md" in artifacts_list:
        prd_content = _fetch_file_content(f"{path_prefix}/prd.md", branch_name)
        if prd_content:
            checks["prd_format"] = _validate_artifact_format(
                "prd.md", prd_content, PRD_REQUIRED_HEADINGS
            )
            if not checks["prd_format"]["pass"]:
                all_passed = False
        else:
            checks["prd_format"] = {
                "pass": False,
                "error": f"Could not fetch prd.md from {branch_name}",
            }
            all_passed = False

    # --- 6. FRD format ---
    if "frd.md" in artifacts_list:
        frd_content = _fetch_file_content(f"{path_prefix}/frd.md", branch_name)
        if frd_content:
            checks["frd_format"] = _validate_artifact_format(
                "frd.md", frd_content, FRD_REQUIRED_HEADINGS
            )
            if not checks["frd_format"]["pass"]:
                all_passed = False
        else:
            checks["frd_format"] = {
                "pass": False,
                "error": f"Could not fetch frd.md from {branch_name}",
            }
            all_passed = False

    # --- 7. spec.json import_metadata ---
    spec_json_content = _fetch_file_content(f"{path_prefix}/spec.json", branch_name)
    if spec_json_content:
        try:
            spec_data = json.loads(spec_json_content)
            metadata = spec_data.get("import_metadata", {})
            meta_found = [k for k in SPEC_JSON_REQUIRED_METADATA_KEYS if k in metadata]
            meta_missing = [
                k for k in SPEC_JSON_REQUIRED_METADATA_KEYS if k not in metadata
            ]
            checks["spec_json_metadata"] = {
                "pass": not meta_missing,
                "found_keys": meta_found,
                "missing_keys": meta_missing,
            }
            if meta_missing:
                all_passed = False
        except json.JSONDecodeError as exc:
            checks["spec_json_metadata"] = {
                "pass": False,
                "error": f"spec.json is not valid JSON: {exc}",
            }
            all_passed = False
    else:
        checks["spec_json_metadata"] = {
            "pass": False,
            "error": f"Could not fetch spec.json from {branch_name}",
        }
        all_passed = False

    # --- Output ---
    output: dict = {"valid": all_passed, "checks": checks}
    if pr_url:
        output["pr_url"] = pr_url

    if json_output:
        print(json.dumps(output))
    else:
        status = "PASSED" if all_passed else "FAILED"
        print(f"Validation {status}")
        if pr_url:
            print(f"  PR: {pr_url}")
        for name, check in checks.items():
            mark = "✓" if check.get("pass") else "✗"
            print(f"  {mark} {name}")
            if not check.get("pass"):
                for key in ("error", "missing", "missing_keys", "unexpected"):
                    if key in check and check[key]:
                        print(f"    {key}: {check[key]}")
                if "frontmatter_keys" in check:
                    fm = check["frontmatter_keys"]
                    if fm.get("missing"):
                        print(f"    frontmatter missing: {fm['missing']}")
                if "headings" in check:
                    hd = check["headings"]
                    if hd.get("missing"):
                        print(f"    headings missing: {hd['missing']}")

    if not all_passed:
        sys.exit(1)


# ---------------------------------------------------------------------------
# PR creation flow
# ---------------------------------------------------------------------------


def create_pr(args: argparse.Namespace) -> None:
    """Create a PR in Faire/project-docs with the spec artifacts."""
    spec_dir = Path(args.spec_dir).resolve()
    spec_id = spec_dir.name
    project_name = args.project.strip()
    artifacts_str = args.artifacts.strip()
    json_output: bool = args.json_output

    if not spec_dir.is_dir():
        _fail(f"Spec directory not found: {spec_dir}", json_output=json_output)

    spec_files_on_disk = [f for f in spec_dir.iterdir() if f.is_file()]
    if not spec_files_on_disk:
        _fail(f"Spec directory is empty: {spec_dir}", json_output=json_output)

    file_pairs = _collect_spec_files(spec_dir)
    if not file_pairs:
        _fail(
            "No files to upload (all excluded by filters)",
            json_output=json_output,
        )

    # --- Resolve base commit ---

    try:
        default_branch, default_sha = _get_default_branch_sha()
    except RuntimeError as exc:
        _fail(str(exc), json_output=json_output)
        return

    branch_name = f"spec/{spec_id}"
    existing_sha = _get_branch_sha(branch_name)
    branch_exists = existing_sha is not None
    base_sha = existing_sha if branch_exists else default_sha

    # --- Create blobs ---

    try:
        blob_pairs: list[tuple[str, str]] = []
        for rel_path, content_b64 in file_pairs:
            blob_sha = _create_blob(content_b64)
            blob_pairs.append((rel_path, blob_sha))
    except RuntimeError as exc:
        _fail(str(exc), json_output=json_output)
        return

    # --- Create tree on top of base ---

    path_prefix = f"projects/{project_name}/.specs/{spec_id}"

    try:
        base_tree_sha = _get_commit_tree_sha(base_sha)
        new_tree_sha = _create_tree(base_tree_sha, blob_pairs, path_prefix)
    except RuntimeError as exc:
        _fail(str(exc), json_output=json_output)
        return

    if new_tree_sha == base_tree_sha:
        _fail(
            "No changes to commit — spec artifacts may already be up to date",
            json_output=json_output,
        )

    # --- Create commit ---

    commit_msg = f"spec: import {args.spec_name} ({project_name}) — {artifacts_str}"

    try:
        new_commit_sha = _create_commit(new_tree_sha, base_sha, commit_msg)
    except RuntimeError as exc:
        _fail(str(exc), json_output=json_output)
        return

    # --- Create or update branch ---

    try:
        _create_or_update_ref(branch_name, new_commit_sha, exists=branch_exists)
    except RuntimeError as exc:
        _fail(str(exc), json_output=json_output)
        return

    # --- Create PR ---

    dest_rel = f"projects/{project_name}/.specs/{spec_id}/"

    pr_title = f"spec: import {args.spec_name}"
    pr_body = _build_pr_body(
        spec_name=args.spec_name,
        description=args.description,
        artifacts_str=artifacts_str,
        dest_rel=dest_rel,
        project_name=project_name,
        source=args.source,
        artifact_format=args.artifact_format,
    )

    try:
        existing_pr_url = _find_existing_pr(branch_name)
        if existing_pr_url:
            if json_output:
                print(
                    json.dumps(
                        {
                            "success": True,
                            "pr_url": existing_pr_url,
                            "branch": branch_name,
                            "project": project_name,
                            "spec_dir": dest_rel,
                            "note": "PR already existed; artifacts pushed to existing branch",
                        }
                    )
                )
            else:
                print(f"PR already exists: {existing_pr_url}")
                print("Artifacts have been pushed to the existing branch.")
            return

        pr_url = _create_pr(branch_name, default_branch, pr_title, pr_body)
    except RuntimeError as exc:
        _fail(
            f"{exc}\n"
            f"The branch was created/updated successfully. "
            f"Create the PR manually:\n"
            f"  gh pr create --repo {GITHUB_REPO} "
            f'--head {branch_name} --title "{pr_title}"',
            json_output=json_output,
        )
        return

    if json_output:
        print(
            json.dumps(
                {
                    "success": True,
                    "pr_url": pr_url,
                    "branch": branch_name,
                    "project": project_name,
                    "spec_dir": dest_rel,
                }
            )
        )
    else:
        print("PR created successfully!")
        print(f"  URL: {pr_url}")
        print(f"  Branch: {branch_name}")
        print(f"  Project: {project_name}")
        print(f"  Spec dir: {dest_rel}")


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Create a PR in Faire/project-docs with imported spec artifacts"
    )
    parser.add_argument(
        "--list-projects",
        action="store_true",
        help="List project directories in the project-docs repo and exit",
    )
    parser.add_argument(
        "--validate",
        action="store_true",
        help="Validate an existing spec-import PR instead of creating one",
    )
    parser.add_argument(
        "--spec-dir",
        help="Path to the spec directory containing imported artifacts",
    )
    parser.add_argument(
        "--spec-name",
        help="Human-readable spec name for the commit/PR title",
    )
    parser.add_argument(
        "--artifacts",
        help="Comma-separated list of imported artifact filenames",
    )
    parser.add_argument(
        "--project",
        help="Project folder name under projects/ in project-docs",
    )
    parser.add_argument(
        "--source",
        default=None,
        help="Source tool that produced the export (e.g. 'sdd-product')",
    )
    parser.add_argument(
        "--format",
        dest="artifact_format",
        default=None,
        help="Format of the imported artifacts (e.g. 'sdd-native')",
    )
    parser.add_argument(
        "--description",
        default=None,
        help="Short description of what was imported",
    )
    parser.add_argument(
        "--json",
        dest="json_output",
        action="store_true",
        help="Output JSON",
    )
    args = parser.parse_args()

    if args.list_projects:
        list_projects(json_output=args.json_output)
        return

    if args.validate:
        missing = []
        for field in ("spec_dir", "artifacts", "project"):
            if not getattr(args, field):
                missing.append(f"--{field.replace('_', '-')}")
        if missing:
            _fail(
                f"Missing required arguments for validation: {', '.join(missing)}",
                json_output=args.json_output,
            )
        validate_pr(args)
        return

    missing = []
    for field in ("spec_dir", "spec_name", "artifacts", "project"):
        if not getattr(args, field):
            missing.append(f"--{field.replace('_', '-')}")
    if missing:
        _fail(
            f"Missing required arguments for PR creation: {', '.join(missing)}",
            json_output=args.json_output,
        )

    create_pr(args)


if __name__ == "__main__":
    main()
