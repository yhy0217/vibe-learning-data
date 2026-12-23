#!/usr/bin/env python3
"""Write or check a run's research handoff: research.json and research.md.

Usage:
  write_research.py pr <path-to-pr_context.json> <out-dir>
  write_research.py check <research-dir>

`pr` projects the pr_analysis merged into a PR run's pr_context.json onto the shared
research.json shape and writes research.json and research.md into <out-dir>, so every
run type hands the generator the same fields. `check` validates a research.json and
its research.md, whoever wrote them, and for a feature run also the extra fields and the
headings of research.md; it prints the problems and exits 1 when there are any. The shape is
in agentic-testing/skills/agentic-testing-research/references/research-handoff.md. Standard
library only.
"""

from __future__ import annotations

import json
import os
import re
import sys
import tempfile
from pathlib import Path
from typing import Any, Mapping, Sequence

SCHEMA_VERSION = 1
RUN_TYPES = ("PR", "feature")
CLIENTS = ("web", "ios", "android")
REPO_CLIENT = {
    "Faire/frontend": "web",
    "Faire/ios": "ios",
    "Faire/android": "android",
}
SHA_PATTERN = re.compile(r"[0-9a-f]{40}")
SUBJECT_PATTERN = re.compile(r"[0-9]+|feature-[a-z0-9]+(?:-[a-z0-9]+)*")
REASON_LIMIT = 100
FEATURE_HEADINGS = (
    "Feature overview",
    "User workflows / journeys",
    "Core behaviors",
    "Per-client research",
    "Settings involved",
    "Discrepancies",
    "Open questions for the author/DRI",
    "Sources",
)
UNTESTABLE_FEATURE_HEADINGS = (
    "Feature overview",
    "Discrepancies",
    "Open questions for the author/DRI",
    "Sources",
)


def text_of(value: Any) -> str:
    return value.strip() if isinstance(value, str) else ""


def dedupe(items: Sequence[dict]) -> list[dict]:
    seen = set()
    kept = []
    for item in items:
        key = json.dumps(item, sort_keys=True)
        if key not in seen:
            seen.add(key)
            kept.append(item)
    return kept


def project_apps(resolved: Mapping[str, Any]) -> list[dict]:
    surfaces = [resolved, *(resolved.get("alternate_surfaces") or [])]
    apps = []
    for surface in surfaces:
        if not isinstance(surface, dict) or not text_of(surface.get("app")):
            continue
        app = {"name": surface["app"]}
        if text_of(surface.get("entry_route")):
            app["entry_route"] = surface["entry_route"]
        apps.append(app)
    return dedupe(apps)


def project_settings(analysis: Mapping[str, Any]) -> list[dict]:
    resolved = analysis.get("resolved") or {}
    found = analysis.get("setting_overrides_found") or {}
    settings: dict[str, dict] = {}
    for key, value in found.items() if isinstance(found, dict) else ():
        settings[key] = {"key": key, "value": value, "gate": False}
    for gate in resolved.get("setting_gates") or []:
        if isinstance(gate, dict) and text_of(gate.get("key")):
            entry = settings.setdefault(gate["key"], {"key": gate["key"]})
            entry["gate"] = True
    return list(settings.values())


def project_pr(context: Mapping[str, Any]) -> dict:
    analysis = context.get("pr_analysis")
    if not isinstance(analysis, dict):
        raise ValueError("pr_context.json has no pr_analysis; run the analysis first")
    testable = analysis.get("is_testable")
    if testable not in (True, False, None):
        raise ValueError("pr_analysis.is_testable must be true, false, or null")
    reason = text_of(analysis.get("reason"))[:REASON_LIMIT].rstrip() or None
    if testable is not True and not reason:
        raise ValueError("a PR that is not testable needs a pr_analysis.reason")
    intent = analysis.get("pr_intent") or {}
    resolved = analysis.get("resolved") or {}
    for name, value in (("pr_intent", intent), ("resolved", resolved)):
        if not isinstance(value, dict):
            raise ValueError(f"pr_analysis.{name} must be an object")
    pr_url = text_of(context.get("pr_url"))
    sources = [{"kind": "pr", "ref": pr_url}] if pr_url else []
    sources += [
        {"kind": "doc", "ref": doc}
        for doc in analysis.get("docs") or []
        if isinstance(doc, str)
    ]
    client = REPO_CLIENT.get(text_of(context.get("repo")))
    return {
        "schema_version": SCHEMA_VERSION,
        "run_type": "PR",
        "subject": text_of(context.get("pr_number")),
        "source_sha": text_of(context.get("head_sha")),
        "testable": testable,
        "reason": reason,
        "summary": text_of(intent.get("actual_behavior"))
        or reason
        or "No summary recorded.",
        "apps": project_apps(resolved) if testable else [],
        "settings": project_settings(analysis) if testable else [],
        "flags_removed": (
            [k for k in analysis.get("flags_removed") or [] if k] if testable else []
        ),
        "clients": [{"client": client, "researched": True}] if client else [],
        "sources": sources,
        "open_questions": [
            note for note in analysis.get("blocked_notes") or [] if text_of(note)
        ],
        "discrepancies": [
            d for d in intent.get("discrepancies") or [] if isinstance(d, dict)
        ],
        "artifacts": {"pr_context": "pr_context.json"},
    }


def render_markdown(research: Mapping[str, Any], analysis: Mapping[str, Any]) -> str:
    verdict = {True: "testable", False: "not testable", None: "unresolved"}[
        research["testable"]
    ]
    lines = [
        f"# Research: PR {research['subject']}",
        "",
        f"Verdict: {verdict}"
        + (f" ({research['reason']})" if research["reason"] else ""),
        "",
        "## Summary",
        "",
        research["summary"],
    ]
    sections = {
        "Apps": [
            f"{app['name']}"
            + (f" at {app['entry_route']}" if "entry_route" in app else "")
            for app in research["apps"]
        ],
        "Settings": [
            f"{s['key']}" + (f" = {s['value']}" if "value" in s else "")
            for s in research["settings"]
        ],
        "Test-worthy changes": [
            f"{c.get('category')}: {c.get('description')} ({c.get('evidence')})"
            for c in analysis.get("test_worthy_changes") or []
            if isinstance(c, dict)
        ],
        "Discrepancies": [
            f"The PR says {d.get('claim')}; the code does {d.get('code_does')}"
            for d in research["discrepancies"]
        ],
        "Open questions": research["open_questions"],
        "Sources": [f"{s['kind']}: {s['ref']}" for s in research["sources"]],
    }
    for title, items in sections.items():
        if items:
            lines += ["", f"## {title}", ""] + [f"- {item}" for item in items]
    lines += [
        "",
        "The full analysis is `pr_context.json`, next to this file.",
        "",
    ]
    return "\n".join(lines)


def problems(research: Any) -> list[str]:
    if not isinstance(research, dict):
        return ["research.json must hold a JSON object"]
    found = []
    if research.get("schema_version") != SCHEMA_VERSION:
        found.append(f"schema_version must be {SCHEMA_VERSION}")
    run_type = research.get("run_type")
    if run_type not in RUN_TYPES:
        found.append(f"run_type must be one of {', '.join(RUN_TYPES)}")
    subject = research.get("subject")
    if not (isinstance(subject, str) and SUBJECT_PATTERN.fullmatch(subject)):
        found.append("subject must be a PR number or feature-<slug>")
    elif run_type == "PR" and not subject.isdigit():
        found.append("a PR run's subject is its PR number")
    elif run_type == "feature" and not subject.startswith("feature-"):
        found.append("a feature run's subject is feature-<slug>")
    sha = research.get("source_sha")
    if not (isinstance(sha, str) and SHA_PATTERN.fullmatch(sha)):
        found.append("source_sha must be 40 lowercase hex characters")
    testable = research.get("testable")
    if testable not in (True, False, None):
        found.append("testable must be true, false, or null")
    reason = research.get("reason")
    if testable is not True and not text_of(reason):
        found.append("reason is required unless testable is true")
    if reason is not None and not (
        isinstance(reason, str) and len(reason) <= REASON_LIMIT
    ):
        found.append(f"reason must be a string of at most {REASON_LIMIT} characters")
    if not text_of(research.get("summary")):
        found.append("summary is required")
    for name in (
        "apps",
        "settings",
        "clients",
        "sources",
        "open_questions",
        "discrepancies",
    ):
        if not isinstance(research.get(name), list):
            found.append(f"{name} must be a list")
    if found:
        return found
    for app in research["apps"]:
        if not (isinstance(app, dict) and text_of(app.get("name"))):
            found.append("every apps entry needs a name")
    for setting in research["settings"]:
        if not (isinstance(setting, dict) and text_of(setting.get("key"))):
            found.append("every settings entry needs a key")
    for client in research["clients"]:
        if not (
            isinstance(client, dict)
            and client.get("client") in CLIENTS
            and isinstance(client.get("researched"), bool)
        ):
            found.append(
                f"every clients entry needs client ({'|'.join(CLIENTS)}) and researched"
            )
    for source in research["sources"]:
        if not (
            isinstance(source, dict)
            and text_of(source.get("kind"))
            and text_of(source.get("ref"))
        ):
            found.append("every sources entry needs a kind and a ref")
    for question in research["open_questions"]:
        if not text_of(question):
            found.append("every open_questions entry must be a non-empty string")
    for item in research["discrepancies"]:
        if not (
            isinstance(item, dict)
            and text_of(item.get("claim"))
            and text_of(item.get("code_does"))
        ):
            found.append("every discrepancies entry needs claim and code_does")
    return found


def headings_of(markdown: str) -> list[str]:
    return [
        match.group(1).strip().strip("*").strip()
        for match in re.finditer(r"^#{1,6}\s+(.+)$", markdown, re.MULTILINE)
    ]


SLACK_FINDING_KINDS = ("requirement", "decision", "issue", "open_question", "link")


def slack_problems(slack: Any) -> list[str]:
    if slack is None:
        return []
    if not isinstance(slack, dict):
        return ["slack must be an object"]
    found = []
    if not isinstance(slack.get("read"), bool):
        found.append("slack.read must be true or false")
    if slack.get("read") is False and not text_of(slack.get("skipped_reason")):
        found.append("slack.skipped_reason is required when slack.read is false")
    channel = slack.get("channel")
    if channel is not None and not text_of(channel):
        found.append("slack.channel must be a non-empty string")
    threads = slack.get("threads", [])
    if not (isinstance(threads, list) and all(text_of(t) for t in threads)):
        found.append("slack.threads must be a list of URLs")
    findings = slack.get("findings")
    if not isinstance(findings, list):
        return [*found, "slack.findings must be a list"]
    if slack.get("read") is False and findings:
        found.append("slack.findings must be empty when slack.read is false")
    for finding in findings:
        if not (
            isinstance(finding, dict)
            and finding.get("kind") in SLACK_FINDING_KINDS
            and text_of(finding.get("summary"))
            and text_of(finding.get("ref"))
        ):
            found.append(
                "every slack.findings entry needs a kind "
                f"({'|'.join(SLACK_FINDING_KINDS)}), a summary, and a ref"
            )
    return found


def feature_problems(research: Mapping[str, Any], markdown: str) -> list[str]:
    found = []
    testable = research.get("testable")
    wanted = FEATURE_HEADINGS if testable is True else UNTESTABLE_FEATURE_HEADINGS
    present = headings_of(markdown)
    for title in wanted:
        if not any(heading.startswith(title) for heading in present):
            found.append(f"research.md has no '{title}' section")
    found += slack_problems(research.get("slack"))
    if testable is not True:
        return found
    if not research["apps"]:
        found.append("a testable feature needs at least one apps entry")
    if not any(
        isinstance(c, dict) and c.get("client") == "web" and c.get("researched") is True
        for c in research["clients"]
    ):
        found.append("clients needs a researched web entry")
    for name in (
        "owners",
        "projects",
        "entity_state_gates",
        "test_specs",
        "skipped_repos",
    ):
        if not isinstance(research.get(name), list):
            found.append(f"{name} must be a list")
    if not isinstance(research.get("localization"), dict):
        found.append("localization must be an object")
    else:
        localization = research["localization"]
        if not isinstance(localization.get("triggered"), bool):
            found.append("localization.triggered must be true or false")
        locales = localization.get("evidence_backed_locales")
        if not (isinstance(locales, list) or text_of(locales)):
            found.append(
                "localization.evidence_backed_locales must be a list of locales, "
                "'none found', or 'UNVERIFIED'"
            )
    if found:
        return found
    if not research["projects"]:
        found.append("a testable feature needs at least one projects entry")
    for owner in research["owners"]:
        if not (
            isinstance(owner, dict)
            and text_of(owner.get("setting_name"))
            and (text_of(owner.get("author")) or text_of(owner.get("dri")))
        ):
            found.append("every owners entry needs a setting_name and an author or dri")
    for project in research["projects"]:
        if not (
            isinstance(project, dict)
            and text_of(project.get("setting_name"))
            and text_of(project.get("project"))
        ):
            found.append("every projects entry needs a setting_name and a project")
    for gate in research["entity_state_gates"]:
        if not (
            isinstance(gate, dict)
            and text_of(gate.get("required_fixture_state"))
            and isinstance(gate.get("server_chosen"), bool)
        ):
            found.append(
                "every entity_state_gates entry needs required_fixture_state "
                "and server_chosen"
            )
    for spec in research["test_specs"]:
        found += spec_problems(spec)
    for commit in research.get("commits") or []:
        if not (
            isinstance(commit, dict)
            and SHA_PATTERN.fullmatch(text_of(commit.get("sha")))
            and text_of(commit.get("repository"))
        ):
            found.append("every commits entry needs a repository and a 40-hex sha")
    return found


def spec_problems(spec: Any) -> list[str]:
    if not (isinstance(spec, dict) and text_of(spec.get("key"))):
        return ["every test_specs entry needs a key"]
    key = spec["key"]
    cases = spec.get("case_ids")
    in_scope = spec.get("in_scope_case_ids")
    excluded = spec.get("excluded")
    if not (
        isinstance(cases, list)
        and isinstance(in_scope, list)
        and isinstance(excluded, list)
    ):
        return [
            f"test_specs[{key}] needs case_ids, in_scope_case_ids, and excluded lists"
        ]
    excluded_ids = [
        item.get("case_id")
        for item in excluded
        if isinstance(item, dict) and text_of(item.get("reason"))
    ]
    if len(excluded_ids) != len(excluded):
        return [f"test_specs[{key}].excluded entries need a case_id and a reason"]
    placed = [*in_scope, *excluded_ids]
    if sorted(map(str, placed)) != sorted(map(str, cases)):
        return [
            f"test_specs[{key}]: every case_id must be in exactly one of "
            "in_scope_case_ids or excluded"
        ]
    return []


def check_directory(directory: Path) -> list[str]:
    markdown = directory / "research.md"
    path = directory / "research.json"
    found = []
    if not markdown.is_file() or not markdown.read_text().strip():
        found.append("research.md is missing or empty")
    if not path.is_file():
        return [*found, "research.json is missing"]
    try:
        research = json.loads(path.read_text())
    except json.JSONDecodeError as error:
        return [*found, f"research.json is not valid JSON: {error}"]
    found += problems(research)
    if not found and research.get("run_type") == "feature" and markdown.is_file():
        found += feature_problems(research, markdown.read_text())
    artifacts = research.get("artifacts") if isinstance(research, dict) else None
    if isinstance(artifacts, dict):
        for name, relative in artifacts.items():
            target = (directory / str(relative)).resolve()
            if directory.resolve() not in target.parents or not target.is_file():
                found.append(
                    f"artifacts.{name} points at {relative!r}, which is missing"
                )
    return found


def write_atomic(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    handle, temporary = tempfile.mkstemp(dir=path.parent, prefix=f".{path.name}.")
    with os.fdopen(handle, "w") as out:
        out.write(text)
    os.replace(temporary, path)


def write_pr(context_path: Path, out_dir: Path) -> dict:
    try:
        context = json.loads(context_path.read_text())
    except (OSError, json.JSONDecodeError) as error:
        raise ValueError(f"cannot read {context_path}: {error}") from error
    if not isinstance(context, dict):
        raise ValueError(f"{context_path} must hold a JSON object")
    research = project_pr(context)
    found = problems(research)
    if found:
        raise ValueError("; ".join(found))
    markdown = render_markdown(research, context["pr_analysis"])
    write_atomic(out_dir / "research.json", json.dumps(research, indent=2) + "\n")
    write_atomic(out_dir / "research.md", markdown)
    return research


def main(argv: Sequence[str] | None = None) -> int:
    args = list(sys.argv[1:] if argv is None else argv)
    try:
        if len(args) == 3 and args[0] == "pr":
            out_dir = Path(args[2])
            write_pr(Path(args[1]), out_dir)
            copy = out_dir / "pr_context.json"
            if copy.resolve() != Path(args[1]).resolve():
                write_atomic(copy, Path(args[1]).read_text())
            found = check_directory(out_dir)
            if found:
                raise ValueError("; ".join(found))
            print(out_dir / "research.json")
            return 0
        if len(args) == 2 and args[0] == "check":
            found = check_directory(Path(args[1]))
            for item in found:
                print(f"- {item}", file=sys.stderr)
            return 1 if found else 0
    except ValueError as error:
        print(f"write_research: {error}", file=sys.stderr)
        return 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
