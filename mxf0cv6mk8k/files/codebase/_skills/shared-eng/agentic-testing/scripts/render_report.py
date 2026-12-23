#!/usr/bin/env python3
"""Compile an agentic test run into a downloadable HTML report.

Reads pr_context.json, test_plan.json and test_run.json as merge_test_run.py wrote them,
and each scenario's seeded/<scenario_id>_seeded_scenario.json from an artifact directory,
copies check evidence and each scenario's screen recording into report/screenshots/,
and writes report/execution-report.html with relative paths.

The HTML is derived from those files. Re-run this script rather than editing the
output — a hand-written report can disagree with test_run.json, and a reviewer
then has no way to tell which one is lying.

Standard library only. Safe to re-run against a finished run.
"""

from __future__ import annotations

import argparse
import html
import json
import re
import shutil
import sys
from datetime import datetime, timezone
from pathlib import Path

IMAGE_SUFFIXES = {".png", ".jpg", ".jpeg", ".webp", ".gif"}
VIDEO_SUFFIXES = {".mp4", ".webm", ".mov"}
FRAME_SUFFIX = ".frame.png"
UNTESTED_HEADINGS = (
    ("not_in_diff", "Not changed by this PR"),
    ("not_observable", "Untestable from the UI"),
)

CATEGORY_META = {
    "happy_path": ("Happy path", "#1a7f37", "#dafbe1"),
    "journey": ("Journey", "#0969da", "#ddf4ff"),
    "regression": ("Regression", "#9a6700", "#fff8c5"),
    "strings": ("Copy", "#8250df", "#fbefff"),
    "boundary": ("Boundary", "#1b7c83", "#d8f3f4"),
    "branch": ("Branch", "#6639ba", "#fbefff"),
    "edge": ("Edge case", "#4c5561", "#eaeef2"),
}

STATUS_META = {
    "passed": ("Passed", "#1a7f37", "#dafbe1"),
    "failed": ("Failed", "#cf222e", "#ffebe9"),
    "invalid_test": ("Invalid test", "#8250df", "#fbefff"),
    "inconclusive": ("Inconclusive", "#9a6700", "#fff8c5"),
    "blocked": ("Blocked", "#4c5561", "#eaeef2"),
}

REVIEW_LABELS = {
    "confirmed_defect": "Confirmed defect",
    "invalid_check": "Invalid check",
    "fixture_issue": "Fixture issue",
    "automation_issue": "Automation issue",
    "environment_issue": "Environment issue",
    "unconfirmed": "Unconfirmed",
}
INVALID_TEST_NOTE = (
    "A check in this test is invalid; correct the test and run it again."
)

VERDICT_META = {
    "pass": ("Passed", "#1a7f37", "#dafbe1"),
    "fail": ("Failed", "#cf222e", "#ffebe9"),
    "blocked": ("Blocked", "#57606a", "#eaeef2"),
    "inconclusive": ("Could not judge", "#9a6700", "#fff8c5"),
    "invalid_check": ("Check unsound", "#8250df", "#fbefff"),
}

MET_REQUIREMENT_STATUSES = {"satisfied", "verified"}

REQUIREMENT_STATUS_LABELS = {
    "unsatisfied": "Not met",
    "deferred_to_execution": "Left to the run to confirm",
}

URL_PATTERN = re.compile(r"https?://[^\s<>\"']+")

TITLE_ACRONYMS = (
    (re.compile(r"\bATC\b", re.I), "add to cart"),
    (re.compile(r"\bPDP\b"), "product details"),
    (re.compile(r"\bMOQ\b"), "minimum order quantity"),
    (re.compile(r"\bSKU\b"), "product code"),
    (re.compile(r"\bFS\b"), "Faire Source"),
)

ENTITY_LABELS = {
    "retailer": "Retailer",
    "brand": "Brand",
    "product": "Product",
    "products": "Product",
    "order": "Order",
    "flash_sale": "Flash sale",
    "collection": "Collection",
    "account": "Account",
    "entity": "Entity",
}

FIELD_LABELS = {
    "token": "token",
    "name": "name",
    "email": "email",
    "password": "password",
    "line_item_count": "line items",
}

CSS = """
  :root { color-scheme: light; }
  * { box-sizing: border-box; }
  body {
    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Helvetica, Arial, sans-serif;
    margin: 0; padding: 32px 20px; background: #f6f8fa; color: #1f2328; line-height: 1.5;
  }
  main { max-width: 1040px; margin: 0 auto; }
  .toolbar { display: flex; justify-content: flex-end; margin: 0 0 12px; }
  .toolbar button {
    background: #fff; border: 1px solid #d1d9e0; border-radius: 6px; cursor: pointer;
    padding: 5px 12px; font-size: 13px; font-weight: 600; color: #1f2328;
  }
  .toolbar button:hover { background: #f3f4f6; }
  h1 { font-size: 26px; line-height: 1.25; margin: 0 0 8px; }
  h1 a { color: #0969da; text-decoration: none; }
  h1 a:hover { text-decoration: underline; }
  .pr-meta { color: #57606a; font-size: 15px; margin: 0 0 4px; }
  .pr-meta strong { color: #1f2328; font-weight: 600; }
  .plan-summary {
    background: #fff; border: 1px solid #d1d9e0; border-radius: 8px;
    padding: 16px 18px; margin: 20px 0 16px; font-size: 15px;
  }
  .plan-summary p { margin: 0 0 8px; }
  .plan-summary p:last-child { margin-bottom: 0; }
  .discrepancies {
    background: #fff8c5; border-left: 3px solid #bf8700; border-radius: 3px;
    padding: 12px 14px; margin: 0 0 16px; font-size: 14px;
  }
  .discrepancies ul { margin: 6px 0 0; padding-left: 20px; }
  .discrepancies li { margin: 0 0 8px; }
  .discrepancies li:last-child { margin-bottom: 0; }
  .discrepancy-field { color: #57606a; }
  .timings { margin: 0 0 20px; font-size: 14px; color: #1f2328; }
  .timings p { margin: 0 0 4px; }
  .tallies { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 18px; margin-bottom: 28px; }
  .tally {
    background: #fff; border: 1px solid #d1d9e0; border-radius: 6px;
    padding: 8px 12px; font-size: 13px;
  }
  .tally .n { font-weight: 600; font-size: 16px; margin-right: 6px; }
  .tally.zero { opacity: 0.4; }
  .needs-attention {
    display: flex; flex-wrap: wrap; align-items: center; gap: 8px;
    margin: -20px 0 24px; font-size: 13px; color: #57606a;
  }
  .attention-chip {
    display: inline-block; border-radius: 999px; padding: 2px 10px;
    font-size: 12px; font-weight: 600; text-decoration: none;
  }
  .attention-chip:hover { text-decoration: underline; }
  .card {
    background: #fff; border: 1px solid #d1d9e0; border-radius: 8px;
    padding: 18px 20px; margin-bottom: 18px;
  }
  .scenario-head {
    display: flex; justify-content: space-between; align-items: flex-start;
    gap: 16px; margin-bottom: 8px;
  }
  .scenario-head h2 { font-size: 17px; margin: 0; flex: 1; line-height: 1.35; }
  .badges { display: flex; flex-direction: column; align-items: flex-end; gap: 6px; flex-shrink: 0; }
  .badge {
    display: inline-block; border-radius: 999px; padding: 2px 10px;
    font-size: 12px; font-weight: 600; white-space: nowrap;
  }
  .ran-in { color: #57606a; font-size: 13px; margin: 0 0 12px; }
  .label {
    text-transform: uppercase; letter-spacing: 0.04em; font-size: 11px;
    font-weight: 700; color: #1f2328; margin: 16px 0 6px;
  }
  .prose { font-size: 14px; margin: 0; }
  .unsound-proof { color: #8250df; font-size: 13px; margin: 6px 0 0; }
  .failure-review { font-size: 13px; margin: 6px 0 0; }
  details.steps { margin-top: 16px; }
  details.steps > summary { font-weight: 700; color: #1f2328; font-size: 14px; }
  .steps-tally { font-weight: 400; color: #57606a; margin-left: 6px; }
  table.steps {
    border-collapse: collapse; width: 100%; font-size: 14px; margin-top: 8px;
    table-layout: fixed;
  }
  table.steps th {
    text-align: left; font-size: 11px; text-transform: uppercase; letter-spacing: 0.04em;
    color: #57606a; background: #f6f8fa; padding: 6px 8px; border-bottom: 1px solid #d1d9e0;
  }
  table.steps td { border-top: 1px solid #eaeef2; padding: 8px; vertical-align: top; }
  table.steps td.step-group { border-top-color: #d1d9e0; }
  table.steps th.n, table.steps td.n { width: 52px; color: #57606a; white-space: nowrap; }
  table.steps th.result, table.steps td.result { width: 132px; }
  table.steps td.none { color: #8c959f; }
  table.steps tr.row-fail td.expected, table.steps tr.row-fail td.result { background: #fff8f7; }
  table.steps .evidence-toggle { margin-top: 4px; }
  .prose.starting-point { margin-top: 8px; }
  ul.requested { margin: 8px 0 0; padding-left: 20px; font-size: 14px; }
  ul.requested li { margin: 2px 0; }
  table.data {
    border-collapse: collapse; width: 100%; font-size: 13px; margin-top: 8px;
  }
  table.data td { border-top: 1px solid #eaeef2; padding: 6px 8px; }
  table.data td:first-child { color: #57606a; white-space: nowrap; width: 40%; }
  code {
    background: #eaeef2; border-radius: 3px; padding: 1px 5px;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px;
  }
  details { margin-top: 8px; }
  details > summary { cursor: pointer; color: #57606a; font-size: 13px; font-weight: 600; }
  details.settings { margin-top: 12px; }
  details.run-info > summary { font-weight: 700; color: #1f2328; }
  details.run-notes, details.skill-notes { margin-top: 16px; }
  details.run-notes > summary, details.skill-notes > summary { font-weight: 700; color: #1f2328; }
  details.skill-notes ul { margin: 6px 0 0; padding-left: 20px; }
  details.run-notes .prose { margin-top: 6px; }
  .settings-list { margin: 8px 0 0; padding: 0; list-style: none; font-size: 13px; }
  .settings-list li { margin: 4px 0; }
  .blocked {
    background: #fff8f7; border-left: 3px solid #cf222e; padding: 10px 12px;
    border-radius: 3px; font-size: 14px; margin-top: 8px;
  }
  .inconclusive-reason {
    background: #fff8c5; border-left: 3px solid #bf8700; padding: 10px 12px;
    border-radius: 3px; font-size: 14px; margin-top: 8px;
  }
  .block-source { font-weight: 700; font-size: 13px; margin-bottom: 4px; }
  .block-note { color: #57606a; font-size: 13px; margin: 4px 0 0; }
  ul.unmet { margin: 8px 0 0; padding-left: 20px; font-size: 14px; }
  ul.unmet li { margin: 6px 0; }
  .unmet-status { color: #57606a; }
  pre.plugin-output {
    white-space: pre-wrap; word-break: break-word; margin: 8px 0 0;
    background: #f6f8fa; border: 1px solid #eaeef2; border-radius: 6px; padding: 10px 12px;
    font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px;
  }
  .evidence {
    color: #57606a; font-size: 13px; line-height: 1.6; margin: 6px 0 0;
    background: #f6f8fa; border: 1px solid #eaeef2; border-radius: 6px;
    padding: 10px 12px;
  }
  .evidence p { margin: 0 0 6px; }
  .evidence p:last-child { margin-bottom: 0; }
  .shots {
    display: flex; flex-wrap: wrap; gap: 10px; margin: 8px 0 16px;
  }
  .shot-wrap { max-width: 220px; }
  .shot-wrap figcaption {
    font-size: 11px; color: #57606a; margin-top: 4px; word-break: break-all;
  }
  img.shot, video.shot {
    display: block; width: 220px; height: auto; max-height: 390px; object-fit: contain;
    border: 1px solid #d1d9e0; border-radius: 4px; background: #f6f8fa;
  }
  details.recording { margin-top: 16px; }
  details.recording > summary { font-weight: 700; color: #1f2328; }
  /* Web recordings show 900px wide, as in the frontend's report; portrait phone
     recordings are held to 640px tall instead. Both keep their aspect ratio. */
  details.recording video {
    display: block; margin-top: 6px; width: auto; height: auto;
    max-width: min(100%, 900px); max-height: 640px; background: #1f2328;
  }
  .recording-note { color: #57606a; font-size: 12px; margin: 4px 0 0; }
  .missing { color: #9a6700; font-size: 13px; }
  .lightbox {
    position: fixed; inset: 0; z-index: 10; background: rgba(15, 18, 22, 0.88);
    display: flex; align-items: center; justify-content: center; gap: 16px; padding: 24px;
  }
  .lightbox[hidden] { display: none; }
  .lightbox figure { margin: 0; text-align: center; }
  .lightbox img {
    display: block; max-width: calc(100vw - 160px); max-height: calc(100vh - 90px);
    border-radius: 6px; background: #fff;
  }
  .lightbox figcaption { color: #f6f8fa; font-size: 13px; margin-top: 8px; }
  .lightbox button {
    background: rgba(255, 255, 255, 0.12); color: #fff; border: 0; border-radius: 999px;
    width: 44px; height: 44px; font-size: 26px; line-height: 1; cursor: pointer;
  }
  .lightbox button:hover { background: rgba(255, 255, 255, 0.25); }
  .lightbox button[hidden] { visibility: hidden; display: block; }
  .lightbox .lb-close { position: absolute; top: 16px; right: 16px; }
  a { color: #0969da; }
  .empty {
    background: #fff; border: 1px solid #d1d9e0; border-radius: 8px; padding: 24px;
  }
"""


TOOLBAR = (
    '<div class="toolbar">'
    '<button type="button" id="toggle-steps">Expand all steps</button></div>'
)

TOGGLE_SCRIPT = """
  (function () {
    var button = document.getElementById("toggle-steps");
    var tables = function () { return document.querySelectorAll("details.steps"); };
    var sync = function () {
      var allOpen = Array.prototype.every.call(tables(), function (d) { return d.open; });
      button.textContent = allOpen ? "Collapse all steps" : "Expand all steps";
      return allOpen;
    };
    button.addEventListener("click", function () {
      var open = !sync();
      tables().forEach(function (d) { d.open = open; });
      sync();
    });
    tables().forEach(function (d) { d.addEventListener("toggle", sync); });
    sync();
  })();
"""


LIGHTBOX = (
    '<div class="lightbox" id="lightbox" hidden role="dialog" aria-modal="true">'
    '<button type="button" class="lb-close" aria-label="Close">×</button>'
    '<button type="button" class="lb-prev" aria-label="Previous screenshot">‹</button>'
    '<figure><img alt=""><figcaption></figcaption></figure>'
    '<button type="button" class="lb-next" aria-label="Next screenshot">›</button>'
    "</div>"
)

# Plain clicks open the viewer; a modified click still opens the file in a new tab.
LIGHTBOX_SCRIPT = """
  (function () {
    var box = document.getElementById("lightbox");
    var img = box.querySelector("img");
    var caption = box.querySelector("figcaption");
    var group = [];
    var index = 0;
    var show = function (next) {
      index = (next + group.length) % group.length;
      var link = group[index];
      img.src = link.getAttribute("href");
      img.alt = link.querySelector("img").alt;
      caption.textContent = img.alt + (group.length > 1 ? "  ·  " + (index + 1) + " of " + group.length : "");
      box.querySelector(".lb-prev").hidden = box.querySelector(".lb-next").hidden = group.length < 2;
    };
    var close = function () { box.hidden = true; img.removeAttribute("src"); };
    document.addEventListener("click", function (event) {
      var link = event.target.closest("a.shot-link");
      if (!link || event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) { return; }
      event.preventDefault();
      group = Array.prototype.slice.call(link.closest(".shots").querySelectorAll("a.shot-link"));
      show(group.indexOf(link));
      box.hidden = false;
    });
    box.querySelector(".lb-close").addEventListener("click", close);
    box.querySelector(".lb-prev").addEventListener("click", function () { show(index - 1); });
    box.querySelector(".lb-next").addEventListener("click", function () { show(index + 1); });
    box.addEventListener("click", function (event) { if (event.target === box) { close(); } });
    document.addEventListener("keydown", function (event) {
      if (box.hidden) { return; }
      if (event.key === "Escape") { close(); }
      else if (event.key === "ArrowLeft") { show(index - 1); }
      else if (event.key === "ArrowRight") { show(index + 1); }
    });
  })();
"""


def esc(value):
    return html.escape("" if value is None else str(value), quote=True)


def format_value(value):
    if isinstance(value, bool):
        return "true" if value else "false"
    return "" if value is None else str(value)


def load_json(path: Path):
    if not path.is_file():
        return None
    return json.loads(path.read_text(encoding="utf-8"))


def parse_iso(value):
    if not value or not isinstance(value, str):
        return None
    text = value.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    try:
        return datetime.fromisoformat(text)
    except ValueError:
        return None


def seconds_between(start, end):
    start_dt = parse_iso(start) if not isinstance(start, datetime) else start
    end_dt = parse_iso(end) if not isinstance(end, datetime) else end
    if start_dt is None or end_dt is None:
        return None
    delta = (end_dt - start_dt).total_seconds()
    if delta < 0:
        return None
    return int(delta)


def format_duration(seconds):
    if seconds is None:
        return None
    try:
        seconds = int(seconds)
    except (TypeError, ValueError):
        return None
    if seconds < 0:
        return None
    if seconds < 60:
        unit = "second" if seconds == 1 else "seconds"
        return f"{seconds} {unit}"
    minutes, rem = divmod(seconds, 60)
    if minutes < 60:
        if rem == 0:
            unit = "minute" if minutes == 1 else "minutes"
            return f"{minutes} {unit}"
        return f"{minutes} minutes {rem} seconds"
    hours, minutes = divmod(minutes, 60)
    if minutes == 0:
        unit = "hour" if hours == 1 else "hours"
        return f"{hours} {unit}"
    hour_unit = "hour" if hours == 1 else "hours"
    return f"{hours} {hour_unit} {minutes} minutes"


def split_sentences(text):
    return [part for part in re.split(r"(?<=\.)\s+", text.strip()) if part]


def capitalize_first(text):
    return text[0].upper() + text[1:] if text else text


def humanize_title(title):
    text = " ".join(str(title or "").replace("_", " ").split())
    for pattern, replacement in TITLE_ACRONYMS:
        text = pattern.sub(replacement, text)
    if text:
        text = text[0].upper() + text[1:]
    return text


def humanize_category(category):
    label, fg, bg = CATEGORY_META.get(category, (None, "#4c5561", "#eaeef2"))
    if label:
        return label, fg, bg
    pretty = str(category or "Scenario").replace("_", " ").strip().capitalize()
    return pretty, fg, bg


def format_when(value):
    dt = parse_iso(value)
    if dt is None:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    dt = dt.astimezone(timezone.utc)
    hour = dt.strftime("%I").lstrip("0") or "12"
    minute = dt.strftime("%M")
    ampm = dt.strftime("%p")
    return f"{dt.strftime('%B')} {dt.day}, {dt.year} at {hour}:{minute} {ampm} UTC"


def badge(label, fg, bg):
    return (
        f'<span class="badge" style="color:{esc(fg)};background:{esc(bg)}">'
        f"{esc(label)}</span>"
    )


def resolve_artifact(pr_dir: Path, scenario_id: str, relative: str):
    if not relative:
        return None
    # Every frame a scenario worker writes lives directly under this scenario's
    # own run_dir, cited as a bare filename -- never a plan-relative, absolute,
    # or traversal path. Resolving to only the basename inside run_dir, then
    # confirming the resolved path is still contained by it, is what keeps a
    # malformed or untrusted test_run.json from reading an unrelated file (a
    # same-named plan-directory file, or an arbitrary path via ../ or /) into
    # the downloadable report. A video frame the Critique cut lives in the same
    # way under critique/<scenario_id>/, and only a .frame.png name is looked up there.
    name = Path(relative).name
    if not name:
        return None
    folders = ("run", "critique") if name.endswith(FRAME_SUFFIX) else ("run",)
    for folder in folders:
        base = (pr_dir / folder / scenario_id).resolve()
        candidate = base / name
        if candidate.is_file() and candidate.resolve().is_relative_to(base):
            return candidate
    return None


def copy_artifact(pr_dir: Path, report_dir: Path, scenario_id: str, relative: str):
    source = resolve_artifact(pr_dir, scenario_id, relative)
    if source is None:
        return None
    dest_dir = report_dir / "screenshots" / scenario_id
    dest_dir.mkdir(parents=True, exist_ok=True)
    dest = dest_dir / source.name
    if not dest.exists() or dest.stat().st_mtime < source.stat().st_mtime:
        shutil.copy2(source, dest)
    return f"screenshots/{scenario_id}/{dest.name}"


def flatten_seeded_data(seeded):
    rows = []
    if not isinstance(seeded, dict):
        return rows

    def add(label, value):
        if value is None or value == "":
            return
        rows.append((label, str(value)))

    def add_entity(kind, entity, index=None):
        prefix = ENTITY_LABELS.get(kind, kind.replace("_", " ").capitalize())
        if index is not None:
            prefix = f"{prefix} {index}"
        if isinstance(entity, str):
            add(prefix, entity)
            return
        if not isinstance(entity, dict):
            return
        for key, value in entity.items():
            field = FIELD_LABELS.get(key, key.replace("_", " "))
            add(f"{prefix} {field}", format_value(value))

    for kind, payload in seeded.items():
        if isinstance(payload, list):
            singular = kind[:-3] + "y" if kind.endswith("ies") else kind.rstrip("s")
            if len(payload) == 1:
                add_entity(singular, payload[0])
            else:
                for index, item in enumerate(payload, start=1):
                    add_entity(singular, item, index)
        elif isinstance(payload, dict):
            add_entity(kind, payload)
        else:
            add(ENTITY_LABELS.get(kind, kind.replace("_", " ").capitalize()), payload)
    return rows


def load_seeded_data(pr_dir: Path, scenario_id: str):
    """The accounts Seed created for one scenario, from seeded/<scenario_id>_seeded_scenario.json.

    V3 keeps them in that file rather than merging them into the plan. A missing or
    unreadable file shows no accounts; it never stops the report.
    """
    if not scenario_id or Path(scenario_id).name != scenario_id:
        return {}
    try:
        document = load_json(pr_dir / "seeded" / f"{scenario_id}_seeded_scenario.json")
    except (OSError, ValueError):
        return {}
    seeded = document.get("seeded_data") if isinstance(document, dict) else None
    return seeded if isinstance(seeded, dict) else {}


def load_seeded_steps(pr_dir: Path, scenario_id: str):
    """The steps Seed rewrote for one scenario, or None when there is no usable file."""
    if not scenario_id or Path(scenario_id).name != scenario_id:
        return None
    try:
        document = load_json(pr_dir / "seeded" / f"{scenario_id}_seeded_scenario.json")
    except (OSError, ValueError):
        return None
    scenario = document.get("scenario") if isinstance(document, dict) else None
    steps = scenario.get("steps") if isinstance(scenario, dict) else None
    return steps if isinstance(steps, list) and steps else None


def judged_rows(row):
    """A run row's judged rows: `steps` (step and expected result shape), else the old `checks`."""
    return row.get("steps") or row.get("checks") or []


def pick_duration(explicit, fallback_seconds):
    if explicit is not None and explicit != "":
        formatted = format_duration(explicit)
        if formatted:
            return formatted
    return format_duration(fallback_seconds)


def load_artifacts(pr_dir: Path):
    context = load_json(pr_dir / "pr_context.json") or {}
    seeded = load_json(pr_dir / "test_plan.seeded.json")
    plan = seeded if seeded is not None else load_json(pr_dir / "test_plan.json")
    run = load_json(pr_dir / "test_run.json")
    if plan is None:
        raise SystemExit(f"no test plan in {pr_dir}")
    if run is None:
        raise SystemExit(f"no test_run.json in {pr_dir}")
    return context, plan, run


def seeding_status_of(scenario):
    status = (scenario or {}).get("seeded_data_status")
    return status if isinstance(status, dict) else {}


def is_seeding_blocked(scenario):
    return seeding_status_of(scenario).get("status") == "blocked"


def linkify(text):
    """Escape text, turning each http(s) URL in it into a link."""
    parts = []
    last = 0
    for match in URL_PATTERN.finditer(text):
        url = match.group(0).rstrip(".,;:)]}")
        start = match.start()
        parts.append(esc(text[last:start]))
        parts.append(f'<a href="{esc(url)}" rel="noopener noreferrer">{esc(url)}</a>')
        last = start + len(url)
    parts.append(esc(text[last:]))
    return "".join(parts)


def render_unmet_requirements(requirements):
    """List the requirement rows seeding did not meet, skipping any row that is not an object."""
    items = []
    for row in requirements if isinstance(requirements, list) else []:
        if not isinstance(row, dict) or row.get("status") in MET_REQUIREMENT_STATUSES:
            continue
        status = row.get("status")
        label = REQUIREMENT_STATUS_LABELS.get(status) or (
            f"Status: {status}" if status else "No status"
        )
        text = capitalize_first(str(row.get("requirement") or "Unnamed requirement"))
        item = f'{esc(text)} <span class="unmet-status">— {esc(label)}</span>'
        if row.get("evidence"):
            item += f'<div class="block-note">{esc(row["evidence"])}</div>'
        items.append(f"<li>{item}</li>")
    if not items:
        return ""
    return f'<ul class="unmet">{"".join(items)}</ul>'


def render_seeding_notes(seeding_status):
    """List seeding's warnings, unmet requirements, and capability follow-up."""
    warnings = seeding_status.get("warnings")
    items = [
        f"<li>{linkify(str(warning))}</li>"
        for warning in (warnings if isinstance(warnings, list) else [])
        if str(warning).strip()
    ]
    parts = [f'<ul class="unmet">{"".join(items)}</ul>'] if items else []
    parts.append(render_unmet_requirements(seeding_status.get("requirements")))
    follow_up = seeding_status.get("capability_follow_up")
    if follow_up and str(follow_up).strip():
        parts.append(
            f'<div class="block-note">Capability follow-up: {linkify(str(follow_up))}</div>'
        )
    return "".join(part for part in parts if part)


def render_plugin_evidence(evidence):
    text = evidence if isinstance(evidence, str) else json.dumps(evidence, indent=2)
    if evidence is None or not text.strip():
        return ""
    return (
        '<details class="plugin-evidence"><summary>What the data seeder reported</summary>'
        f'<pre class="plugin-output">{linkify(text)}</pre></details>'
    )


def render_block(run_reason, seeding_status, source="Blocked during the run"):
    """Say why a scenario was blocked, and whether the plan, seeding, or the run blocked it.

    Args:
        run_reason: The message from test_run.json, if any.
        seeding_status: The plan's seeded_data_status when seeding blocked the
            scenario, otherwise None.
        source: Who blocked it, when seeding did not.
    """
    if seeding_status is None:
        if not run_reason:
            return ""
        return (
            f'<div class="blocked"><div class="block-source">{esc(source)}</div>'
            f"<div>{esc(run_reason)}</div></div>"
        )
    reason = seeding_status.get("reason")
    parts = [
        '<div class="blocked">',
        '<div class="block-source">Blocked while seeding data</div>',
        f'<div>{esc(reason or "No reason given.")}</div>',
    ]
    if run_reason and str(run_reason).strip() != str(reason or "").strip():
        parts.append(f'<div class="block-note">{esc(run_reason)}</div>')
    parts.append(render_seeding_notes(seeding_status))
    parts.append(render_plugin_evidence(seeding_status.get("plugin_evidence")))
    parts.append("</div>")
    return "\n".join(part for part in parts if part)


def render_data_section(
    scenario, titles_by_id=None, title="Data used for this test", starting_point=None
):
    seeded = scenario.get("seeded_data") or {}
    rows = flatten_seeded_data(seeded)
    shared = scenario.get("shared_with") or seeding_status_of(scenario).get(
        "shared_with"
    )
    requested = scenario.get("data") or []

    if not rows and not shared and not requested and not starting_point:
        return ""

    parts = [f'<details class="data"><summary>{esc(title)}</summary>']
    if starting_point:
        parts.append(
            f'<p class="prose starting-point">Starting point: {esc(starting_point)}</p>'
        )
    if requested:
        items = "".join(f"<li>{esc(capitalize_first(item))}</li>" for item in requested)
        parts.append(f'<ul class="requested">{items}</ul>')
    if shared:
        other_title = (titles_by_id or {}).get(shared) or humanize_title(shared)
        parts.append(
            f'<p class="prose">This test reused the dataset from “{esc(other_title)}”.</p>'
        )
    if rows:
        body = "".join(
            f"<tr><td>{esc(label)}</td><td><code>{esc(value)}</code></td></tr>"
            for label, value in rows
        )
        parts.append(f'<table class="data">{body}</table>')
    parts.append("</details>")
    return "\n".join(parts)


def render_settings(overrides):
    if not overrides:
        return ""
    items = "".join(
        f"<li><code>{esc(key)}</code> = <code>{esc(format_value(value))}</code></li>"
        for key, value in overrides.items()
    )
    return '<div class="label">Settings</div>' f'<ul class="settings-list">{items}</ul>'


def render_media(href, label):
    suffix = Path(href).suffix.lower()
    caption = esc(label)
    if suffix in IMAGE_SUFFIXES:
        return (
            f'<figure class="shot-wrap"><a class="shot-link" href="{esc(href)}" target="_blank" rel="noopener">'
            f'<img class="shot" alt="{caption}" src="{esc(href)}"></a>'
            f"<figcaption>{caption}</figcaption></figure>"
        )
    if suffix in VIDEO_SUFFIXES:
        return (
            f'<figure class="shot-wrap"><video class="shot" controls preload="metadata" src="{esc(href)}"></video>'
            f"<figcaption>{caption}</figcaption></figure>"
        )
    return f'<div><a href="{esc(href)}">{caption}</a></div>'


def render_recording(pr_dir, report_dir, scenario_id, video):
    href = copy_artifact(pr_dir, report_dir, scenario_id, video) if video else None
    if href is None:
        return ""
    return (
        '<details class="recording"><summary>Recording</summary>'
        f'<video controls preload="metadata" src="{esc(href)}"></video>'
        f'<p class="recording-note"><a href="{esc(href)}" download>Download video</a>'
        " · Idle stretches are cut.</p>"
        "</details>"
    )


def scenario_title(titles_by_id, scenario_id):
    return titles_by_id.get(scenario_id) or humanize_title(scenario_id)


def is_index(value):
    # bool is an int subclass; True would read as index 1.
    return isinstance(value, int) and not isinstance(value, bool)


def check_number(value):
    """A failure review's check_id, the check's 1-based position, or None."""
    if isinstance(value, str) and value.strip().isdigit():
        value = int(value)
    return value if is_index(value) and value > 0 else None


def report_status(row):
    """The status the report shows for a test_run.json row; the row keeps its own.

    A failed row is an invalid test only when every failed check has failure
    reviews and every review names a failed check and says `invalid_check`.
    Anything else, including a missing or unmapped review, stays failed.
    """
    status = row.get("status") or "blocked"
    if status != "failed":
        return status
    failed = {
        number
        for number, check in enumerate(judged_rows(row), start=1)
        if check.get("verdict") == "fail"
    }
    reviewed = set()
    for review in row.get("failure_reviews") or []:
        number = check_number(review.get("check_id"))
        if number not in failed or review.get("classification") != "invalid_check":
            return "failed"
        reviewed.add(number)
    return "invalid_test" if failed and reviewed == failed else "failed"


def reviews_by_check(row):
    reviews = {}
    for review in row.get("failure_reviews") or []:
        reviews.setdefault(check_number(review.get("check_id")), []).append(review)
    return reviews


def render_reviews(reviews):
    return "".join(
        '<p class="failure-review"><strong>'
        f"{esc(REVIEW_LABELS.get(review.get('classification'), 'Unclassified'))}:"
        f"</strong> {esc(review.get('reason') or '')}"
        + (f" {esc(review['evidence'])}" if review.get("evidence") else "")
        + "</p>"
        for review in reviews
    )


def describe_unsound_proof(proof, scenario_id, titles_by_id, checks=()):
    kind = proof.get("kind")
    index = proof.get("check_index")
    if kind == "contradicts_passed_check" and is_index(index):
        # check_index is 0-based; the page numbers checks from 1.
        if 0 <= index < len(checks):
            other = (
                checks[index].get("expected_result")
                or checks[index].get("check")
                or f"check {index + 1}"
            )
            return f"Contradicts “{other}”, which passed."
        return f"Contradicts check {index + 1}, which passed."
    if kind == "pre_existing" and proof.get("artifacts"):
        frames = ", ".join(Path(a).name for a in proof["artifacts"])
        proof_id = proof.get("scenario_id") or scenario_id
        if proof_id != scenario_id:
            other_title = scenario_title(titles_by_id, proof_id)
            return f"Already present in “{other_title}”, where the change does not produce it — see {frames}."
        return f"Already present before the change was exercised — see {frames}."
    return ""


def check_media(pr_dir, report_dir, scenario_id, check, titles_by_id):
    """Copy one check's evidence frames into the report and render each one."""
    verdict = check.get("verdict") or "inconclusive"
    proof = (check.get("unsound_proof") or {}) if verdict == "invalid_check" else {}
    # A reconciled proof can cite another scenario's frames, which live in its run dir.
    proof_id = proof.get("scenario_id") or scenario_id
    sourced = [(scenario_id, a) for a in check.get("artifacts") or []]
    sourced += [
        (proof_id, a)
        for a in proof.get("artifacts") or []
        if (proof_id, a) not in sourced
    ]
    media = []
    for source_id, artifact in sourced:
        href = copy_artifact(pr_dir, report_dir, source_id, artifact)
        if href:
            # Frame names repeat across scenarios; name the source of a borrowed one.
            caption = Path(href).name
            if source_id != scenario_id:
                caption = f"From “{scenario_title(titles_by_id, source_id)}”: {caption}"
            media.append(render_media(href, caption))
    return media, bool(sourced)


def step_of(check, step_count):
    """The step a check was judged after: 0 is the starting point, before step 1.

    A check without a valid `step_number` (`step` on an old `checks` row) is an outcome of the whole scenario, so it sits on
    the last step.
    """
    step = check.get("step_number", check.get("step"))
    if is_index(step) and 0 <= step <= step_count:
        return step
    return step_count


def render_expected(
    check, scenario_id, titles_by_id, checks, media, cited, reviews, verified=True
):
    verdict = check.get("verdict") or "inconclusive"
    proof = (check.get("unsound_proof") or {}) if verdict == "invalid_check" else {}
    parts = [
        esc(check.get("expected_result") or check.get("check", "")),
        render_reviews(reviews),
    ]
    if verified and check.get("evidence"):
        lines = "".join(f"<p>{esc(s)}</p>" for s in split_sentences(check["evidence"]))
        parts.append(
            '<details class="evidence-toggle"><summary>How this was verified</summary>'
            f'<div class="evidence">{lines}</div></details>'
        )
    proof_text = describe_unsound_proof(proof, scenario_id, titles_by_id, checks)
    if proof_text:
        parts.append(f'<p class="unsound-proof">{esc(proof_text)}</p>')
        if proof.get("kind") == "pre_existing" and proof.get("outside_change"):
            parts.append(f'<p class="unsound-proof">{esc(proof["outside_change"])}</p>')
    if media:
        parts.append(
            f'<details class="evidence-toggle"><summary>Screenshots ({len(media)})</summary>'
            f'<div class="shots">{"".join(media)}</div></details>'
        )
    elif cited:
        parts.append(
            '<p class="missing">Evidence files were listed but not found on disk.</p>'
        )
    else:
        parts.append(
            '<p class="missing">No screenshot was captured for this check.</p>'
        )
    return "".join(parts)


def render_step_table(
    pr_dir,
    report_dir,
    steps,
    entry_state,
    checks,
    scenario_id,
    titles_by_id,
    status,
    reviews,
    step_shape=False,
):
    """One row per step: what to do, what should happen, and whether it did.

    `step_shape` is the step and expected result layout: each step has one expected result with a
    verdict, and a screenshot shows under it, without the evidence text.
    """
    step_count = len(steps)
    by_step = {}
    for number, check in enumerate(checks, start=1):
        by_step.setdefault(step_of(check, step_count), []).append((number, check))

    rows = []
    if entry_state or by_step.get(0):
        rows.append(("Start", entry_state or "Starting point", by_step.get(0, [])))
    for number, step in enumerate(steps, start=1):
        rows.append((str(number), step, by_step.get(number, [])))
    if not rows:
        return ""

    body = []
    for label, action, step_checks in rows:
        span = max(len(step_checks), 1)
        head = (
            f'<td class="n step-group" rowspan="{span}">{esc(label)}</td>'
            f'<td class="step-group" rowspan="{span}">{esc(action)}</td>'
        )
        if not step_checks:
            body.append(
                f"<tr>{head}"
                '<td class="expected none step-group">—</td>'
                '<td class="result none step-group">—</td></tr>'
            )
            continue
        for index, (number, check) in enumerate(step_checks):
            verdict = check.get("verdict") or "inconclusive"
            verdict_label, fg, bg = VERDICT_META.get(
                verdict, VERDICT_META["inconclusive"]
            )
            group = " step-group" if index == 0 else ""
            row_class = ' class="row-fail"' if verdict == "fail" else ""
            media, cited = check_media(
                pr_dir, report_dir, scenario_id, check, titles_by_id
            )
            expected = render_expected(
                check,
                scenario_id,
                titles_by_id,
                checks,
                media,
                cited,
                reviews.get(number, ()) if verdict == "fail" else (),
                verified=not step_shape,
            )
            body.append(
                f"<tr{row_class}>{head if index == 0 else ''}"
                f'<td class="expected{group}">'
                f"{expected}</td>"
                f'<td class="result{group}">{badge(verdict_label, fg, bg)}</td></tr>'
            )

    passed = sum(1 for check in checks if check.get("verdict") == "pass")
    noun = "steps" if step_shape else "checks"
    tally = f"{passed} of {len(checks)} {noun} passed" if checks else f"No {noun}"
    step_word = "step" if step_count == 1 else "steps"
    # A passing scenario needs no reading, so only the rest open on load.
    is_open = " open" if status != "passed" else ""
    return (
        f'<details class="steps"{is_open}>'
        f"<summary>{step_count} {step_word}"
        f'<span class="steps-tally">· {esc(tally)}</span></summary>'
        '<table class="steps"><thead><tr>'
        + (
            '<th class="n">#</th><th>Step</th><th>Expected result</th>'
            '<th class="result">Verdict</th>'
            if step_shape
            else '<th class="n">Step</th><th>Action</th><th>Expected behavior</th>'
            '<th class="result">Result</th>'
        )
        + f'</tr></thead><tbody>{"".join(body)}</tbody></table></details>'
    )


def render_ran_on(plan_scenario, run_scenario):
    device = run_scenario.get("device") or {}
    viewport = device.get("viewport") or plan_scenario.get("viewport")
    dimensions = plan_scenario.get("viewport_dimensions")
    model = device.get("model")
    items = []
    if viewport or dimensions:
        size = " ".join(
            f"<code>{esc(value)}</code>" for value in (viewport, dimensions) if value
        )
        items.append(f"Viewport {size}")
    if model:
        items.append(f"Device <code>{esc(model)}</code>")
    if not items:
        return ""
    return f'<p class="ran-in">{" · ".join(items)}</p>'


def render_scenario(
    pr_dir, report_dir, plan_scenario, run_scenario, number, titles_by_id=None
):
    scenario = dict(plan_scenario)
    result = dict(run_scenario or {})
    scenario_id = scenario.get("id") or result.get("id") or "scenario"
    if not scenario.get("seeded_data"):
        scenario["seeded_data"] = load_seeded_data(pr_dir, scenario_id)
    title = humanize_title(scenario.get("title") or scenario_id)
    category_label, cat_fg, cat_bg = humanize_category(scenario.get("category"))
    status = report_status(result)
    status_label, st_fg, st_bg = STATUS_META.get(status, STATUS_META["blocked"])
    duration = pick_duration(result.get("duration_seconds"), None)
    ran_in = f"Ran in {duration}" if duration else "Execution time was not recorded"

    parts = [
        f'<article class="card" id="scenario-{number}">',
        '<div class="scenario-head">',
    ]
    parts.append(f"<h2>{number}. {esc(title)}</h2>")
    parts.append(
        '<div class="badges">'
        f"{badge(category_label, cat_fg, cat_bg)}"
        f"{badge(status_label, st_fg, st_bg)}"
        "</div></div>"
    )
    parts.append(f'<p class="ran-in">{esc(ran_in)}</p>')
    parts.append(render_ran_on(scenario, result))

    if scenario.get("blocked_reason") and status == "blocked":
        parts.append(
            render_block(
                result.get("message") or scenario["blocked_reason"],
                None,
                "Blocked before the run",
            )
        )
    elif is_seeding_blocked(scenario):
        parts.append(render_block(result.get("message"), seeding_status_of(scenario)))
    elif status == "blocked":
        parts.append(render_block(result.get("message"), None))
    elif status == "inconclusive" and result.get("message"):
        parts.append(
            '<div class="inconclusive-reason"><div class="block-source">Why this was inconclusive</div>'
            f'<div>{esc(result["message"])}</div></div>'
        )
    elif status == "invalid_test":
        parts.append(
            '<div class="inconclusive-reason"><div class="block-source">Invalid test</div>'
            f"<div>{esc(INVALID_TEST_NOTE)}</div>"
            f'{render_reviews(result.get("failure_reviews") or [])}</div>'
        )

    plan_steps = scenario.get("steps") or []
    step_shape = "steps" in result or any(isinstance(step, dict) for step in plan_steps)
    if step_shape:
        plan_steps = load_seeded_steps(pr_dir, scenario_id) or plan_steps
        steps = [
            str(step.get("step") or "") if isinstance(step, dict) else step
            for step in plan_steps
        ]
        checks = judged_rows(result) or [
            {
                "step_number": number,
                "expected_result": step["expected_result"],
                "verdict": "inconclusive",
            }
            for number, step in enumerate(plan_steps, start=1)
            if isinstance(step, dict) and step.get("expected_result")
        ]
    else:
        steps = plan_steps
        checks = result.get("checks") or []
        if not checks and scenario.get("checks"):
            checks = [
                {
                    "check": text,
                    "verdict": "inconclusive",
                    "evidence": "",
                    "artifacts": [],
                }
                for text in scenario["checks"]
            ]
    parts.append(render_settings(scenario.get("setting_overrides") or {}))
    parts.append(
        render_data_section(
            scenario,
            titles_by_id,
            "Prerequisites" if step_shape else "Data used for this test",
            scenario.get("entry_state") if step_shape else None,
        )
    )
    parts.append(
        render_step_table(
            pr_dir,
            report_dir,
            steps,
            None if step_shape else scenario.get("entry_state"),
            checks,
            scenario_id,
            titles_by_id or {},
            status,
            reviews_by_check(result),
            step_shape,
        )
    )
    parts.append(render_recording(pr_dir, report_dir, scenario_id, result.get("video")))

    if result.get("observations"):
        parts.append(
            '<details class="run-notes"><summary>Run notes</summary>'
            f'<p class="prose">{esc(result["observations"])}</p></details>'
        )
    parts.append(render_skill_notes(result.get("skill_notes")))
    parts.append("</article>")
    return "\n".join(part for part in parts if part)


DEVICE_FIELD_LABELS = (
    ("versionName", "App version"),
    ("variant", "Build variant"),
    ("app_id", "App"),
    ("emulator", "Emulator"),
    ("avd_name", "Emulator"),
    ("model", "Device"),
    ("animations_disabled", "Animations disabled"),
    ("git_branch", "Built from branch"),
)


def render_run_info(run):
    device = run.get("device") or {}
    environment = run.get("environment") or "unknown"
    executed = format_when(run.get("executed_at")) or "an unknown time"

    rows = [
        ("Environment", f"<code>{esc(environment)}</code>"),
        ("Executed", esc(executed)),
    ]
    seen_labels = set()
    for key, label in DEVICE_FIELD_LABELS:
        if label in seen_labels or key not in device:
            continue
        value = device[key]
        if value in (None, ""):
            continue
        if isinstance(value, bool):
            value = "Yes" if value else "No"
        rows.append((label, f"<code>{esc(value)}</code>"))
        seen_labels.add(label)

    body = "".join(
        f"<tr><td>{esc(label)}</td><td>{value}</td></tr>" for label, value in rows
    )
    return (
        '<details class="run-info"><summary>Build &amp; device</summary>'
        f'<table class="data">{body}</table></details>'
    )


def render_discrepancies(discrepancies):
    items = []
    for entry in discrepancies or []:
        if not isinstance(entry, dict):
            continue
        parts = [
            f'<div><span class="discrepancy-field">{label}:</span> {esc(entry[key])}</div>'
            for key, label in (
                ("claim", "The description says"),
                ("code_does", "The code does"),
                ("consequence", "What a user sees"),
            )
            if entry.get(key)
        ]
        if parts:
            items.append(f"<li>{''.join(parts)}</li>")
    if not items:
        return ""
    return (
        '<div class="discrepancies"><strong>Description vs. code</strong>'
        f"<ul>{''.join(items)}</ul></div>"
    )


def report_subject(plan, run):
    number = run.get("pr_number") or plan.get("pr_number")
    if number or not str(plan.get("subject") or run.get("subject") or "").startswith(
        "feature-"
    ):
        return f"pull request {number or ''}"
    return f"feature {str(plan.get('subject') or run.get('subject')).removeprefix('feature-')}"


def render_skill_notes(notes):
    """Critique's notes on another skill, collapsed; they never change a verdict."""
    items = [
        f"<li><strong>{esc(note['target_skill'])}</strong> · {esc(note['rule'])}: "
        f"{esc(note['suggestion'])}</li>"
        for note in notes or []
        if isinstance(note, dict)
        and note.get("target_skill")
        and note.get("rule")
        and note.get("suggestion")
    ]
    if not items:
        return ""
    return (
        '<details class="skill-notes"><summary>Skill notes</summary>'
        f"<ul>{''.join(items)}</ul></details>"
    )


def render_untested(untested_changes):
    sections = []
    for kind, heading in UNTESTED_HEADINGS:
        items = [
            f"<li>{esc(entry['change'])}"
            + (
                f' <span class="discrepancy-field">— {esc(entry["reason"])}</span>'
                if entry.get("reason")
                else ""
            )
            + "</li>"
            for entry in untested_changes or []
            if isinstance(entry, dict)
            and entry.get("change")
            and entry.get("kind") == kind
        ]
        if items:
            sections.append(
                f'<div class="discrepancies"><strong>{heading}</strong>'
                f"<ul>{''.join(items)}</ul></div>"
            )
    return "".join(sections)


def render_header(context, plan, run):
    pr_number = (
        context.get("pr_number") or plan.get("pr_number") or run.get("pr_number") or ""
    )
    subject = plan.get("subject") or run.get("subject") or ""
    pr_title = context.get("pr_title") or ""
    pr_url = context.get("pr_url") or ""
    author = context.get("author") or ""
    head = context.get("head_branch") or ""
    base = context.get("base_branch") or "main"

    if not pr_number and str(subject).startswith("feature-"):
        heading = f"<h1>Feature {esc(str(subject).removeprefix('feature-'))}</h1>"
    elif pr_url:
        heading = f'<h1><a href="{esc(pr_url)}">Pull request {esc(pr_number)}</a></h1>'
    else:
        heading = f"<h1>Pull request {esc(pr_number)}</h1>"

    lines = [heading]
    if pr_title:
        lines.append(f'<p class="pr-meta">{esc(pr_title)}</p>')
    if head:
        lines.append(
            f'<p class="pr-meta">Proposed from <strong>{esc(head)}</strong> into '
            f"<strong>{esc(base)}</strong></p>"
        )
    if author:
        lines.append(f'<p class="pr-meta">Opened by <strong>{esc(author)}</strong></p>')

    summary = plan.get("plan_summary") or run.get("run_summary") or ""
    if summary:
        summary_lines = "".join(f"<p>{esc(s)}</p>" for s in split_sentences(summary))
        lines.append(f'<div class="plan-summary">{summary_lines}</div>')

    discrepancies_html = render_discrepancies(plan.get("discrepancies"))
    if discrepancies_html:
        lines.append(discrepancies_html)

    untested_html = render_untested(plan.get("untested_changes"))
    if untested_html:
        lines.append(untested_html)

    plan_notes_html = render_skill_notes(run.get("skill_notes"))
    if plan_notes_html:
        lines.append(plan_notes_html)

    plan_time = pick_duration(
        plan.get("generation_duration_seconds"),
        seconds_between(context.get("timestamp"), plan.get("generated_at")),
    )
    seed_time = pick_duration(
        plan.get("seeding_duration_seconds"),
        seconds_between(plan.get("generated_at"), plan.get("seeded_at")),
    )
    # This is deliberately wall-clock, not a sum of each stage's self-reported
    # duration: it is meant to capture the full elapsed time the automation took
    # end to end, including any crash, retry, or wait in between -- not just
    # active work time. context.timestamp is stamped at the very start of the
    # pipeline (test-case-generator's first action); executed_at is stamped only once,
    # after execution's own retries are already resolved and every scenario is
    # in.
    total_time = pick_duration(
        None,
        seconds_between(context.get("timestamp"), run.get("executed_at")),
    )
    timing_lines = ['<div class="timings">']
    if plan_time:
        timing_lines.append(f"<p>Test scenarios generated in {esc(plan_time)}.</p>")
    else:
        timing_lines.append("<p>Time to generate test scenarios was not recorded.</p>")
    if plan.get("seeded_at") or plan.get("seeding_duration_seconds") is not None:
        if seed_time:
            timing_lines.append(f"<p>Data seeded in {esc(seed_time)}.</p>")
        else:
            timing_lines.append("<p>Time to seed data was not recorded.</p>")
    if total_time:
        timing_lines.append(
            f"<p><strong>Overall runtime: {esc(total_time)}.</strong></p>"
        )
    else:
        timing_lines.append("<p><strong>Overall runtime was not recorded.</strong></p>")
    timing_lines.append("</div>")
    lines.extend(timing_lines)
    lines.append(render_run_info(run))
    return "\n".join(lines)


def report_totals(scenarios):
    """Scenario counts by report status, the ones the page, comment, and Slack show."""
    counts = {key: 0 for key in STATUS_META}
    for scenario in scenarios:
        status = report_status(scenario)
        counts[status] = counts.get(status, 0) + 1
    return counts


def render_tallies(scenarios):
    counts = report_totals(scenarios)
    chips = ['<div class="tallies">']
    for status, (label, fg, _bg) in STATUS_META.items():
        count = counts.get(status, 0)
        chips.append(
            f'<div class="tally{" zero" if not count else ""}" '
            f'style="border-left:4px solid {esc(fg)}">'
            f'<span class="n">{count}</span>{esc(label)}</div>'
        )
    chips.append("</div>")
    return "\n".join(chips)


def render_needs_attention(ordered_ids, run_by_id, plan_by_id):
    items = []
    for number, sid in enumerate(ordered_ids, start=1):
        status = report_status(run_by_id.get(sid) or {})
        if status == "passed":
            continue
        label, fg, bg = STATUS_META.get(status, STATUS_META["blocked"])
        if status == "blocked" and (plan_by_id.get(sid) or {}).get("blocked_reason"):
            label = "Blocked before the run"
        elif status == "blocked" and is_seeding_blocked(plan_by_id.get(sid)):
            label = "Blocked while seeding"
        items.append(
            f'<a class="attention-chip" href="#scenario-{number}" '
            f'style="color:{esc(fg)};background:{esc(bg)}">#{number} {esc(label)}</a>'
        )
    if not items:
        return ""
    return (
        '<div class="needs-attention"><strong>Needs attention:</strong>'
        f'{"".join(items)}</div>'
    )


def render_html(pr_dir: Path, report_dir: Path, context, plan, run):
    plan_by_id = {scenario["id"]: scenario for scenario in plan.get("scenarios") or []}
    run_scenarios = run.get("scenarios") or []
    run_by_id = {scenario.get("id"): scenario for scenario in run_scenarios}

    ordered_ids = [scenario["id"] for scenario in plan.get("scenarios") or []]
    for scenario in run_scenarios:
        sid = scenario.get("id")
        if sid and sid not in ordered_ids:
            ordered_ids.append(sid)

    titles_by_id = {
        sid: humanize_title(scenario.get("title") or sid)
        for sid, scenario in plan_by_id.items()
    }
    cards = []
    for number, sid in enumerate(ordered_ids, start=1):
        cards.append(
            render_scenario(
                pr_dir,
                report_dir,
                plan_by_id.get(sid, {"id": sid}),
                run_by_id.get(sid, {}),
                number,
                titles_by_id,
            )
        )

    return "\n".join(
        [
            "<!DOCTYPE html>",
            '<html lang="en">',
            "<head>",
            '<meta charset="utf-8">',
            '<meta name="viewport" content="width=device-width, initial-scale=1">',
            f"<title>Agentic test report — {esc(report_subject(plan, run))}</title>",
            f"<style>{CSS}</style>",
            "</head>",
            "<body>",
            "<main>",
            render_header(context, plan, run),
            render_tallies(run_scenarios),
            render_needs_attention(ordered_ids, run_by_id, plan_by_id),
            TOOLBAR if cards else "",
            *cards,
            "</main>",
            LIGHTBOX if cards else "",
            f"<script>{TOGGLE_SCRIPT}{LIGHTBOX_SCRIPT}</script>" if cards else "",
            "</body>",
            "</html>",
        ]
    )


def write_readme(report_dir: Path):
    (report_dir / "README.txt").write_text(
        "Open execution-report.html in a browser.\n"
        "Download or copy this whole folder — screenshots live beside the HTML "
        "and will not load if you take only the file.\n",
        encoding="utf-8",
    )


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Render an agentic testing HTML report."
    )
    parser.add_argument(
        "artifact_dir",
        help="tmp/agentic-testing/PR_<n> (or an absolute path to that directory)",
    )
    args = parser.parse_args(argv)

    pr_dir = Path(args.artifact_dir).expanduser().resolve()
    if not pr_dir.is_dir():
        raise SystemExit(f"artifact directory not found: {pr_dir}")

    context, plan, run = load_artifacts(pr_dir)
    report_dir = pr_dir / "report"
    if report_dir.exists():
        shutil.rmtree(report_dir)
    report_dir.mkdir(parents=True)

    html_text = render_html(pr_dir, report_dir, context, plan, run)
    html_path = report_dir / "execution-report.html"
    html_path.write_text(html_text, encoding="utf-8")
    write_readme(report_dir)

    screenshot_count = sum(
        1 for _ in (report_dir / "screenshots").rglob("*") if _.is_file()
    )
    verdict = {
        "html": str(html_path),
        "dir": str(report_dir),
        "scenarios": len(run.get("scenarios") or []),
        "totals": report_totals(run.get("scenarios") or []),
        "screenshots": screenshot_count,
    }
    json.dump(verdict, sys.stdout)
    sys.stdout.write("\n")
    if not (run.get("scenarios") or []):
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
