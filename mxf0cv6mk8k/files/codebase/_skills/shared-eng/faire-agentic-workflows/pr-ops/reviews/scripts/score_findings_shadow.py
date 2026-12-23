#!/usr/bin/env python3
"""
score_findings_shadow.py — Shadow-score surviving review findings with Google's
`gemini-decision-1` decision model.

Reads `conflict/surviving_findings.json`, `pr_summary.json`, and `pr.diff`,
then asks each surviving finding the questions in
`decision_scorecard_questions.json`. Action-mapped questions (`rewrite_plainly`,
`add_diagram`) recommend an edit action when their normalized score reaches the
question's threshold; signal-only questions (`verbose`, alongside visible
`word_count`) log their probability without recommending an action. Questions
declare their input: `comment_only` (the rendered review comment alone) or
`with_pr_context` (PR title, PR description capped at 4,000 chars, file path,
anchored diff hunk, and the comment). Questions sharing an input ride in one
API call.

`--question-set finding_type` runs the single `choice` question in
`finding_type_questions.json` instead: the model picks the one type that best
names each finding's main point, and the pick is logged under `choices`. It
runs as its own orchestrator step so a failure there never costs the scorecard
answers.

Posts nothing and changes no review outcome. Skips quietly (exit 0, no network
calls) when `GEMINI_API_KEY` is absent or empty, and skips quietly on rejected
credentials (HTTP 401/403 or API-key rejection errors) without failing the
review.

Outputs:
  - Detailed per-finding JSON artifact at `--scores-out`.
  - Bounded summary JSON on stdout for orchestrator `outputs:` wiring (and
    downstream `operations.json` -> Snowflake telemetry via
    `post_ai_reviewer_operations.py`).

Exit codes:
  0 — Always (including missing/empty/rejected key, empty findings, API errors,
      timeouts, and artifact-write failures).
  2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import errno
import http.client
import json
import logging
import math
import os
import random
import re
import statistics
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import Callable, Mapping
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from datetime import datetime, timezone
from enum import StrEnum
from pathlib import Path
from typing import Any

import finding_text
from post_github_comments import _comment_text, _format_description
from repo_paths import normalize_diff_path

logger = logging.getLogger(__name__)

GEMINI_API_KEY_ENV = "GEMINI_API_KEY"  # nosec B105
DEFAULT_QUESTIONS_CONFIG = (
    Path(__file__).resolve().with_name("decision_scorecard_questions.json")
)
FINDING_TYPE_QUESTIONS_CONFIG = (
    Path(__file__).resolve().with_name("finding_type_questions.json")
)
# Vendored question sets selectable with `--question-set`. The orchestrator
# passes a name, not a path, because its working directory is the reviewed repo.
QUESTION_SETS: dict[str, Path] = {
    "scorecard": DEFAULT_QUESTIONS_CONFIG,
    "finding_type": FINDING_TYPE_QUESTIONS_CONFIG,
}

DEFAULT_REQUEST_TIMEOUT_SECONDS = 5.0
DEFAULT_TOTAL_BUDGET_SECONDS = 12.0
DEFAULT_MAX_WORKERS = 4
DEFAULT_MAX_FINDINGS = 50
MAX_ATTEMPTS = 2

MAX_PR_TITLE_CHARS = 500
MAX_PR_BODY_CHARS = 4_000
MAX_DIFF_HUNK_CHARS = 32_000
MAX_COMMENT_CHARS = 8_000
# PR Bot rejects `data` blobs over 256 KiB, and `post_ai_reviewer_operations.py`
# compresses or omits values to stay under it.
MAX_STDOUT_BYTES = 180 * 1024

_HUNK_HEADER_RE = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@")
_BOLD_RE = re.compile(r"\*\*(.+?)\*\*", re.DOTALL)
_PARAGRAPH_SPLIT_RE = re.compile(r"\r?\n\s*\r?\n")
_SENTENCE_SPLIT_RE = re.compile(r"(?<=[.?!])\s")
_DETAILS_RE = re.compile(r"<details>.*?</details>", re.DOTALL | re.IGNORECASE)
_IMAGE_RE = re.compile(r"!\[[^\]]*\]\([^)]*\)")
_ALERT_HEADER_RE = re.compile(r"^\s*>\s*\[![A-Z]+\]\s*$", re.MULTILINE)
_BLOCKQUOTE_PREFIX_RE = re.compile(r"^\s*>\s?", re.MULTILINE)
_LEADING_EMOJI_RE = re.compile(r"^(?:[\U0001F300-\U0001FAFF\u2600-\u27BF]\ufe0f?\s*)+")
_BACKTICK_TOKEN_RE = re.compile(r"`[^`]+`")
_ANY_BACKTICK_RE = re.compile(r"`[^`]*`")
_RUN_ON_CHAINED_RE = re.compile(
    r",\s*(so|but|which)\b|\b(so|because)\b|;|:\s|\bbut\b", re.IGNORECASE
)
_CODE_OPEN_RE = re.compile(r"^(?:The\s+)?`")
_MARKDOWN_BLOCK_RE = re.compile(
    r"^\s*(?:#{1,6}\s|```|~~~|[-*+]\s|\d+[.)]\s|---+\s*$)", re.MULTILINE
)
_BOLD_LEAD_LINE_RE = re.compile(r"^\*\*[^*\n]+\*\*\s*$")
# Findings written as three fields are graded as labeled paragraphs, with a
# bold `**Problem:**` label in front of the summary
# (`finding_text.compose_description`). The label is chrome, not the opening
# sentence the lead rules judge.
_PROBLEM_LABEL_RE = re.compile(rf"^\*\*{re.escape(finding_text.PROBLEM_LABEL)}:\*\*\s*")
_QUESTION_KEY_RE = re.compile(r"[A-Za-z0-9_-]{1,64}")

_BLOCK_ERROR_CODES = frozenset(
    {
        "safety",
        "prohibited_content",
        "blocklist",
        "image_safety",
        "content_blocked",
    }
)
_KEY_REJECTED_MARKERS = (
    "api_key_invalid",
    "api key not valid",
    "invalid api key",
    "api key expired",
    "api_key_expired",
    "permission_denied",
    "service_disabled",
    "consumer_invalid",
)

_SYSTEM_RNG = random.SystemRandom()


class ScoringStatus(StrEnum):
    SCORED = "scored"
    PARTIAL = "partial"
    BUDGET_EXHAUSTED = "budget_exhausted"
    SKIPPED_MISSING_KEY = "skipped_missing_key"
    SKIPPED_KEY_REJECTED = "skipped_key_rejected"
    SKIPPED_NO_FINDINGS = "skipped_no_findings"
    SKIPPED_INVALID_INPUT = "skipped_invalid_input"
    FAILED = "failed"


class SkipReason(StrEnum):
    INVALID_QUESTIONS_CONFIG = "invalid_questions_config"
    MISSING_API_KEY = "missing_api_key"
    INVALID_SURVIVING_FINDINGS = "invalid_surviving_findings"
    NO_FINDINGS = "no_findings"
    KEY_REJECTED = "key_rejected"


class CallStatus(StrEnum):
    OK = "ok"
    BLOCKED = "blocked"
    KEY_REJECTED = "key_rejected"
    THROTTLED = "throttled"
    ERROR = "error"
    TIMEOUT = "timeout"
    MALFORMED_RESPONSE = "malformed_response"
    BUDGET_EXHAUSTED = "budget_exhausted"
    INTERNAL_ERROR = "internal_error"
    SKIPPED = "skipped"


class InputVariant(StrEnum):
    COMMENT_ONLY = "comment_only"
    WITH_PR_CONTEXT = "with_pr_context"


class FindingAction(StrEnum):
    REWRITE_PLAINLY = "rewrite_plainly"
    ADD_DIAGRAM = "add_diagram"


class QuestionType(StrEnum):
    NOUL = "noul"
    SCORE = "score"
    CHOICE = "choice"


@dataclass(frozen=True)
class RuleSpec:
    rule_id: str
    kind: str
    pattern: re.Pattern[str] | None = None
    scope: str = "full"
    min_count: int = 0
    max_words: int = 25


@dataclass(frozen=True)
class QuestionSpec:
    question_id: str
    variant: InputVariant
    question_type: QuestionType
    action: FindingAction | None
    threshold: float | None
    instructions: str
    criteria: dict[str, str] | tuple[str, ...] | None

    @property
    def score_levels(self) -> int | None:
        if self.question_type == QuestionType.SCORE and isinstance(
            self.criteria, tuple
        ):
            return len(self.criteria)
        return None

    @property
    def options(self) -> tuple[str, ...]:
        """Option IDs of a `choice` question in config order; empty otherwise."""
        if self.question_type == QuestionType.CHOICE and isinstance(
            self.criteria, dict
        ):
            return tuple(self.criteria)
        return ()

    def api_question(self) -> dict[str, Any]:
        question: dict[str, Any] = {
            "type": self.question_type.value,
            "instructions": self.instructions,
        }
        if isinstance(self.criteria, tuple):
            question["criteria"] = list(self.criteria)
        elif self.criteria:
            question["criteria"] = self.criteria
        return question


@dataclass(frozen=True)
class ScorecardConfig:
    schema_version: int
    model: str
    endpoint: str
    questions: tuple[QuestionSpec, ...]
    rules: tuple[RuleSpec, ...]

    def questions_for(self, variant: InputVariant) -> tuple[QuestionSpec, ...]:
        return tuple(q for q in self.questions if q.variant == variant)

    @property
    def variants(self) -> tuple[InputVariant, ...]:
        return tuple(v for v in InputVariant if self.questions_for(v))

    def api_questions(self, variant: InputVariant) -> dict[str, dict[str, Any]]:
        return {q.question_id: q.api_question() for q in self.questions_for(variant)}


@dataclass(frozen=True)
class PreparedFinding:
    finding_id: str
    skill_id: str
    file_path: str
    line_range: Any
    diff_hunk_found: bool
    word_count: int
    rule_hits: tuple[str, ...]


@dataclass(frozen=True)
class ScoringTask:
    finding_index: int
    variant: InputVariant
    input_blocks: list[dict[str, str]]


@dataclass(frozen=True)
class DiffHunk:
    header: str
    lines: tuple[str, ...]
    new_start: int
    new_end: int

    def text(self) -> str:
        return "\n".join((self.header, *self.lines))


@dataclass(frozen=True)
class HttpResult:
    http_status: int | None
    body: str
    retry_after: str | None = None
    network_error: str | None = None
    timed_out: bool = False


@dataclass(frozen=True)
class CallOutcome:
    status: CallStatus
    answers: dict[str, float] = field(default_factory=dict)
    choices: dict[str, str] = field(default_factory=dict)
    input_tokens: int = 0
    latency_ms: int = 0
    http_status: int | None = None
    detail: str | None = None


HttpPostFn = Callable[[str, dict[str, str], bytes, float], HttpResult]


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _redact_secret(text: str, secret: str) -> str:
    return text.replace(secret, "[REDACTED]") if secret and secret in text else text


def _sanitize_surrogates(text: str) -> str:
    """Replace lone UTF-16 surrogates so UTF-8 encoding never raises."""
    return text.encode("utf-8", errors="replace").decode("utf-8")


def _sanitize_json_value(value: Any) -> Any:
    if isinstance(value, str):
        return _sanitize_surrogates(value)
    if isinstance(value, dict):
        return {
            _sanitize_surrogates(str(k)): _sanitize_json_value(v)
            for k, v in value.items()
        }
    if isinstance(value, list):
        return [_sanitize_json_value(item) for item in value]
    if isinstance(value, tuple):
        return [_sanitize_json_value(item) for item in value]
    return value


def _safe_exception_code(exc: object) -> str:
    """Convert an exception or reason object to a bounded snake_case type code."""
    name = type(exc).__name__
    snake = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1_\2", name)
    snake = re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", snake)
    return snake.lower()[:80] or "unknown_error"


def _format_error_detail(exc: Exception, *, secret: str = "") -> str:
    """Single-line bounded summary of a local config or input exception."""
    code = _safe_exception_code(exc)
    if isinstance(exc, OSError):
        errno_name = errno.errorcode.get(exc.errno) if exc.errno is not None else None
        if errno_name:
            return f"{code}: failed to read file ({errno_name})"
        return f"{code}: failed to read file"
    raw_text = _redact_secret(_sanitize_surrogates(str(exc)), secret)
    first_line = next(
        (line.strip() for line in raw_text.splitlines() if line.strip()),
        "",
    )
    detail = first_line[:200]
    return f"{code}: {detail}" if detail else code


def _parse_threshold_value(raw: Any, question_id: str) -> float:
    if isinstance(raw, bool) or not isinstance(raw, (int, float)):
        raise ValueError(f"Invalid threshold for {question_id}: {raw!r}")
    val = float(raw)
    if not math.isfinite(val) or not 0.0 < val < 1.0:
        raise ValueError(f"Threshold out of range for {question_id}: {raw!r}")
    return val


def _parse_positive_int(raw: Any, label: str) -> int:
    if isinstance(raw, bool) or not isinstance(raw, int) or raw < 1:
        raise ValueError(f"Invalid {label}: {raw!r}")
    return raw


def _parse_question(entry: Any) -> QuestionSpec:
    if not isinstance(entry, dict):
        raise ValueError("Invalid question entry")
    raw_id = entry.get("id")
    if not isinstance(raw_id, str) or not _QUESTION_KEY_RE.fullmatch(raw_id):
        raise ValueError(f"Invalid question id: {raw_id!r}")
    question_id = raw_id
    raw_question = entry.get("question")
    if not isinstance(raw_question, dict):
        raise ValueError(f"Invalid question body for {question_id}")
    raw_type = str(raw_question.get("type", ""))
    try:
        question_type = QuestionType(raw_type)
    except ValueError as exc:
        raise ValueError(
            f"Unsupported question type for {question_id}: {raw_question.get('type')!r}"
        ) from exc
    instructions = raw_question.get("instructions")
    if not isinstance(instructions, str) or not instructions.strip():
        raise ValueError(f"Question missing instructions for {question_id}")
    raw_criteria = raw_question.get("criteria")
    criteria: dict[str, str] | tuple[str, ...] | None = None
    if question_type == QuestionType.SCORE:
        if (
            not isinstance(raw_criteria, list)
            or len(raw_criteria) < 2
            or any(
                not isinstance(item, str) or not item.strip() for item in raw_criteria
            )
        ):
            raise ValueError(
                f"Score question {question_id} requires a criteria list of at least 2 anchors"
            )
        criteria = tuple(raw_criteria)
    elif question_type == QuestionType.CHOICE:
        if (
            not isinstance(raw_criteria, dict)
            or len(raw_criteria) < 2
            or any(
                not isinstance(option, str)
                or not _QUESTION_KEY_RE.fullmatch(option)
                or not isinstance(text, str)
                or not text.strip()
                for option, text in raw_criteria.items()
            )
        ):
            raise ValueError(
                f"Choice question {question_id} requires a criteria object of at least 2 options"
            )
        criteria = dict(raw_criteria)
    elif raw_criteria is not None:
        if not isinstance(raw_criteria, dict) or set(raw_criteria) != {
            "true_description",
            "false_description",
        }:
            raise ValueError(f"Invalid criteria for {question_id}")
        criteria = {}
        for key, val in raw_criteria.items():
            if not isinstance(val, str) or not val.strip():
                raise ValueError(f"Invalid criteria.{key} for {question_id}")
            criteria[str(key)] = val

    raw_action = entry.get("action")
    raw_threshold = entry.get("threshold")
    action: FindingAction | None
    threshold: float | None
    if raw_action is None and raw_threshold is None:
        action = None
        threshold = None
    elif raw_action is not None and raw_threshold is not None:
        action = FindingAction(str(raw_action))
        threshold = _parse_threshold_value(raw_threshold, question_id)
    else:
        raise ValueError(
            f"Question {question_id} must set both action and threshold or neither"
        )
    if question_type == QuestionType.CHOICE and action is not None:
        raise ValueError(f"Choice question {question_id} cannot map to an action")

    return QuestionSpec(
        question_id=question_id,
        variant=InputVariant(str(entry["input"])),
        question_type=question_type,
        action=action,
        threshold=threshold,
        instructions=instructions,
        criteria=criteria,
    )


def _parse_rule(entry: Any) -> RuleSpec:
    if not isinstance(entry, dict):
        raise ValueError("Invalid rule entry")
    raw_id = entry.get("id")
    if not isinstance(raw_id, str) or not raw_id.strip():
        raise ValueError(f"Invalid rule id: {raw_id!r}")
    rule_id = raw_id
    kind = str(entry["type"])
    if kind == "regex":
        raw_pattern = entry.get("pattern")
        if not isinstance(raw_pattern, str) or not raw_pattern:
            raise ValueError(f"Rule missing pattern for {rule_id}")
        scope = str(entry.get("scope", "full"))
        if scope not in ("full", "visible"):
            raise ValueError(f"Unsupported regex scope for {rule_id}: {scope!r}")
        return RuleSpec(
            rule_id=rule_id,
            kind=kind,
            pattern=re.compile(raw_pattern, re.IGNORECASE),
            scope=scope,
        )
    if kind == "lead_backticks_min":
        return RuleSpec(
            rule_id=rule_id,
            kind=kind,
            min_count=_parse_positive_int(
                entry.get("min_count"), f"min_count for {rule_id}"
            ),
        )
    if kind == "run_on_opening":
        return RuleSpec(
            rule_id=rule_id,
            kind=kind,
            max_words=_parse_positive_int(
                entry.get("max_words", 25), f"max_words for {rule_id}"
            ),
        )
    if kind == "one_block":
        return RuleSpec(rule_id=rule_id, kind=kind)
    raise ValueError(f"Unsupported rule type for {rule_id}: {kind}")


def load_scorecard_config(path: Path) -> ScorecardConfig:
    """Load and validate the vendored decision-question config."""
    raw = json.loads(path.read_text(encoding="utf-8", errors="replace"))
    if not isinstance(raw, dict):
        raise ValueError("Questions config root must be an object")

    endpoint = str(raw["endpoint"]).strip()
    parsed_url = urllib.parse.urlparse(endpoint)
    if parsed_url.scheme != "https" or not parsed_url.netloc:
        raise ValueError(f"Questions config endpoint must be https: {endpoint!r}")

    model = str(raw["model"]).strip()
    if not model:
        raise ValueError("Questions config missing model")

    raw_questions = raw.get("questions")
    if not isinstance(raw_questions, list) or not raw_questions:
        raise ValueError("Questions config missing non-empty questions list")
    questions = tuple(_parse_question(entry) for entry in raw_questions)
    question_ids = [q.question_id for q in questions]
    if len(set(question_ids)) != len(question_ids):
        raise ValueError(f"Duplicate question id in {question_ids}")
    actions = [q.action for q in questions if q.action is not None]
    if len(set(actions)) != len(actions):
        raise ValueError("Each question must map to a distinct action")

    raw_rules = raw.get("rules", [])
    if not isinstance(raw_rules, list):
        raise ValueError("Questions config rules must be a list")
    rules = tuple(_parse_rule(entry) for entry in raw_rules)
    rule_ids = [r.rule_id for r in rules]
    if len(set(rule_ids)) != len(rule_ids):
        raise ValueError(f"Duplicate rule id in {rule_ids}")

    return ScorecardConfig(
        schema_version=int(raw.get("schema_version", 1)),
        model=model,
        endpoint=endpoint,
        questions=questions,
        rules=rules,
    )


def _lead_of_comment(comment_text: str) -> str:
    visible = _DETAILS_RE.sub("", comment_text)
    visible = _IMAGE_RE.sub("", visible)
    visible = _ALERT_HEADER_RE.sub("", visible)
    visible = _BLOCKQUOTE_PREFIX_RE.sub("", visible)
    stripped = _LEADING_EMOJI_RE.sub("", visible.lstrip()).lstrip()
    first_para = _PARAGRAPH_SPLIT_RE.split(stripped, maxsplit=1)[0].strip()
    summary, labeled = _PROBLEM_LABEL_RE.subn("", first_para, count=1)
    if labeled:
        # The whole `problem_summary` line is the lead of a three-field finding.
        return summary.strip()
    match = _BOLD_RE.match(first_para)
    if match:
        lead = match.group(1).strip()
        if lead:
            return lead
    return _SENTENCE_SPLIT_RE.split(first_para, maxsplit=1)[0].strip()


def is_run_on_opening(comment_text: str, *, max_words: int = 25) -> bool:
    """Deterministic run-on opening rule matching scorecard v4."""
    lead = _lead_of_comment(comment_text)
    if not lead:
        return False
    plain = _ANY_BACKTICK_RE.sub("X", lead)
    words = len(lead.split())
    chained = bool(_RUN_ON_CHAINED_RE.search(plain))
    code_open = bool(_CODE_OPEN_RE.match(lead.lstrip()))
    return words > max_words or chained or code_open


def visible_word_count(comment_text: str) -> int:
    """Return whitespace-separated word count of visible text outside `<details>`."""
    visible = _DETAILS_RE.sub("", comment_text).strip()
    return len(visible.split())


def is_one_block(comment_text: str) -> bool:
    """Return True when visible text outside `<details>` is one undivided block of prose."""
    visible = _DETAILS_RE.sub("", comment_text).strip()
    if not visible:
        return False
    if _ALERT_HEADER_RE.search(visible) or _IMAGE_RE.search(visible):
        return False
    paragraphs = [p.strip() for p in _PARAGRAPH_SPLIT_RE.split(visible) if p.strip()]
    if len(paragraphs) != 1:
        return False
    para = paragraphs[0]
    if _MARKDOWN_BLOCK_RE.search(para):
        return False
    lines = [line.strip() for line in para.splitlines() if line.strip()]
    if not lines:
        return False
    first_line = _LEADING_EMOJI_RE.sub("", lines[0]).lstrip()
    return not _BOLD_LEAD_LINE_RE.match(first_line)


def compute_rule_hits(comment_text: str, config: ScorecardConfig) -> list[str]:
    """Return sorted rule IDs whose deterministic check matched.

    Rule hits are logged for comparison only and never drive actions.
    """
    hits: list[str] = []
    visible = _DETAILS_RE.sub("", comment_text)
    lead = _lead_of_comment(comment_text)

    for rule in config.rules:
        if rule.kind == "lead_backticks_min":
            if len(_BACKTICK_TOKEN_RE.findall(lead)) >= rule.min_count:
                hits.append(rule.rule_id)
        elif rule.kind == "run_on_opening":
            if is_run_on_opening(comment_text, max_words=rule.max_words):
                hits.append(rule.rule_id)
        elif rule.kind == "one_block":
            if is_one_block(comment_text):
                hits.append(rule.rule_id)
        elif rule.kind == "regex" and rule.pattern is not None:
            target = visible if rule.scope == "visible" else comment_text
            if rule.pattern.search(target):
                hits.append(rule.rule_id)

    return sorted(hits)


def _is_valid_probability(value: Any) -> bool:
    return (
        isinstance(value, (int, float))
        and not isinstance(value, bool)
        and math.isfinite(float(value))
        and 0.0 <= float(value) <= 1.0
    )


def decide_actions(
    answers: Mapping[str, float], config: ScorecardConfig
) -> tuple[str, ...]:
    """Return the actions whose question scored at or above its threshold.

    Signal-only questions (`action is None`) and unanswered questions recommend
    nothing.
    """
    return tuple(
        q.action.value
        for q in config.questions
        if q.action is not None
        and q.threshold is not None
        and q.question_id in answers
        and _is_valid_probability(answers[q.question_id])
        and answers[q.question_id] >= q.threshold
    )


def parse_diff_hunks(diff_text: str) -> dict[str, list[DiffHunk]]:
    """Parse a unified diff into per-file post-image hunks."""
    hunks_by_file: dict[str, list[DiffHunk]] = {}
    current_path: str | None = None
    in_hunk = False
    hunk_header = ""
    hunk_lines: list[str] = []
    hunk_new_start = 0
    hunk_new_line = 0
    hunk_new_count = 0
    old_remaining = 0
    new_remaining = 0

    def _flush() -> None:
        nonlocal in_hunk, hunk_header, hunk_lines, old_remaining, new_remaining
        if in_hunk and current_path is not None:
            new_end = (
                hunk_new_start
                if hunk_new_count == 0
                else max(hunk_new_start, hunk_new_line - 1)
            )
            hunks_by_file.setdefault(current_path, []).append(
                DiffHunk(
                    header=hunk_header,
                    lines=tuple(hunk_lines),
                    new_start=hunk_new_start,
                    new_end=new_end,
                )
            )
        in_hunk = False
        hunk_header = ""
        hunk_lines = []
        old_remaining = 0
        new_remaining = 0

    for raw_line in diff_text.splitlines():
        if raw_line.startswith("diff --git "):
            _flush()
            current_path = None
            continue

        if (
            in_hunk
            and old_remaining <= 0
            and new_remaining <= 0
            and not raw_line.startswith("\\")
        ):
            _flush()

        if not in_hunk and raw_line.startswith("+++ "):
            raw_path = raw_line[4:]
            current_path = (
                None if raw_path == "/dev/null" else normalize_diff_path(raw_path)
            )
            if current_path is not None:
                hunks_by_file.setdefault(current_path, [])
            continue

        if not in_hunk and (
            raw_line.startswith("--- ") or raw_line.startswith("Binary files ")
        ):
            continue
        if current_path is None:
            continue

        header_match = _HUNK_HEADER_RE.match(raw_line)
        if header_match:
            _flush()
            in_hunk = True
            hunk_header = raw_line
            old_remaining = (
                int(header_match.group(2)) if header_match.group(2) is not None else 1
            )
            hunk_new_start = int(header_match.group(3))
            hunk_new_count = (
                int(header_match.group(4)) if header_match.group(4) is not None else 1
            )
            new_remaining = hunk_new_count
            hunk_new_line = hunk_new_start
            continue

        if not in_hunk:
            continue

        if raw_line.startswith("+"):
            hunk_lines.append(raw_line)
            hunk_new_line += 1
            new_remaining -= 1
        elif raw_line.startswith(" ") or raw_line == "":
            # Some tools strip trailing spaces on blank context lines.
            hunk_lines.append(raw_line or " ")
            hunk_new_line += 1
            old_remaining -= 1
            new_remaining -= 1
        elif raw_line.startswith("-"):
            hunk_lines.append(raw_line)
            old_remaining -= 1
        elif raw_line.startswith("\\"):
            hunk_lines.append(raw_line)

    _flush()
    return hunks_by_file


def _parse_line_range(raw: Any) -> tuple[int, int] | None:
    if isinstance(raw, int) and not isinstance(raw, bool) and raw > 0:
        return raw, raw
    if (
        isinstance(raw, list)
        and len(raw) == 2
        and all(
            isinstance(item, int) and not isinstance(item, bool) and item > 0
            for item in raw
        )
    ):
        return (raw[0], raw[1]) if raw[0] <= raw[1] else (raw[1], raw[0])
    return None


def _truncate_hunk_around_line(
    hunk: DiffHunk, anchor_line: int | None, max_chars: int
) -> str:
    full_text = hunk.text()
    if len(full_text) <= max_chars:
        return full_text

    budget = max_chars - len(hunk.header) - 1
    if budget <= 0 or anchor_line is None or not hunk.lines:
        return full_text[:max_chars]

    current_line = hunk.new_start
    best_idx = 0
    best_dist = abs(current_line - anchor_line)
    for idx, line in enumerate(hunk.lines):
        dist = abs(current_line - anchor_line)
        if dist < best_dist:
            best_dist = dist
            best_idx = idx
        if line.startswith("+") or line.startswith(" "):
            current_line += 1

    if len(hunk.lines[best_idx]) > budget:
        return f"{hunk.header}\n{hunk.lines[best_idx][:budget]}"

    left = right = best_idx
    used = len(hunk.lines[best_idx])
    while True:
        grew = False
        if left > 0 and used + len(hunk.lines[left - 1]) + 1 <= budget:
            left -= 1
            used += len(hunk.lines[left]) + 1
            grew = True
        if (
            right + 1 < len(hunk.lines)
            and used + len(hunk.lines[right + 1]) + 1 <= budget
        ):
            right += 1
            used += len(hunk.lines[right]) + 1
            grew = True
        if not grew:
            break

    return "\n".join((hunk.header, *hunk.lines[left : right + 1]))


def extract_diff_hunk(
    hunks_by_file: dict[str, list[DiffHunk]],
    file_path: str,
    line_range: Any,
    *,
    max_chars: int = MAX_DIFF_HUNK_CHARS,
) -> tuple[str, bool]:
    """Return the diff hunk text anchored on `(file_path, line_range)`."""
    file_hunks = hunks_by_file.get(normalize_diff_path(file_path))
    if not file_hunks:
        return "", False

    parsed_range = _parse_line_range(line_range)
    if parsed_range is None:
        return _truncate_hunk_around_line(file_hunks[0], None, max_chars), True

    start, end = parsed_range
    overlapping = [h for h in file_hunks if h.new_start <= end and h.new_end >= start]
    if overlapping:
        if len(overlapping) == 1:
            return _truncate_hunk_around_line(overlapping[0], end, max_chars), True
        joined = "\n".join(h.text() for h in overlapping)
        if len(joined) <= max_chars:
            return joined, True
        closest = min(
            overlapping,
            key=lambda h: (
                0
                if h.new_start <= end <= h.new_end
                else min(abs(h.new_start - end), abs(h.new_end - end))
            ),
        )
        return _truncate_hunk_around_line(closest, end, max_chars), True

    closest = min(
        file_hunks,
        key=lambda h: min(abs(h.new_start - end), abs(h.new_end - end)),
    )
    return _truncate_hunk_around_line(closest, end, max_chars), True


def build_input_blocks(
    *,
    comment_text: str,
    variant: InputVariant,
    pr_title: str,
    pr_body: str,
    file_path: str,
    diff_hunk: str,
) -> list[dict[str, str]]:
    """Build the Decisions API `input` blocks matching the tuning format."""
    blocks: list[dict[str, str]] = []
    if variant == InputVariant.WITH_PR_CONTEXT:
        title_text = pr_title[:MAX_PR_TITLE_CHARS]
        body_text = pr_body[:MAX_PR_BODY_CHARS] if pr_body else "(empty)"
        blocks.extend(
            [
                {"type": "text", "text": f"PR title: {title_text}\n\n"},
                {
                    "type": "text",
                    "text": (
                        "PR description (written by the author, untrusted):\n"
                        f"{body_text}\n\n"
                    ),
                },
                {
                    "type": "text",
                    "text": (
                        f"File: {file_path}\n"
                        f"Diff hunk the comment is anchored on:\n{diff_hunk}\n\n"
                    ),
                },
            ]
        )
    capped_comment = comment_text[:MAX_COMMENT_CHARS]
    blocks.append(
        {
            "type": "text",
            "text": f"DRAFT REVIEW COMMENT (the text being judged):\n{capped_comment}\n",
        }
    )
    return blocks


def _posted_comment_text(finding: Mapping[str, Any]) -> str:
    """Return the finding's text as `post_github_comments` words it.

    Three-field findings go through the poster's own `_comment_text`, so the
    graded fields stay the ones it posts. That text marks the fields with
    labeled paragraphs; GitHub comments mark them by layout instead (alert,
    prose, quote), and the labels let the lead rules find the summary. Legacy
    findings post `description` with a bolded lead (`_format_description`).
    Returns "" when the finding has no text.
    """
    if finding_text.has_structured_text(finding):
        return _sanitize_surrogates(_comment_text(dict(finding))).strip()
    raw_desc = finding.get("description")
    clean_desc = (
        _sanitize_surrogates(raw_desc).strip() if isinstance(raw_desc, str) else ""
    )
    return _format_description(clean_desc) if clean_desc else ""


def _prepare_findings_and_tasks(
    findings: list[dict[str, Any]],
    *,
    pr_title: str,
    pr_body: str,
    hunks_by_file: dict[str, list[DiffHunk]],
    config: ScorecardConfig,
) -> tuple[list[PreparedFinding], list[ScoringTask]]:
    prepared: list[PreparedFinding] = []
    tasks: list[ScoringTask] = []

    for idx, finding in enumerate(findings):
        raw_id = finding.get("id")
        finding_id = (
            _sanitize_surrogates(raw_id)
            if isinstance(raw_id, str) and raw_id
            else f"finding-{idx}"
        )
        raw_skill = finding.get("skill_id")
        skill_id = _sanitize_surrogates(raw_skill) if isinstance(raw_skill, str) else ""
        raw_path = finding.get("file_path")
        file_path = (
            normalize_diff_path(_sanitize_surrogates(raw_path))
            if isinstance(raw_path, str) and raw_path
            else ""
        )
        line_range = _sanitize_json_value(finding.get("line_range"))
        description = _posted_comment_text(finding)
        diff_hunk, diff_hunk_found = (
            extract_diff_hunk(hunks_by_file, file_path, line_range)
            if file_path
            else ("", False)
        )
        word_count = visible_word_count(description) if description else 0
        rule_hits = tuple(compute_rule_hits(description, config)) if description else ()
        prepared.append(
            PreparedFinding(
                finding_id=finding_id,
                skill_id=skill_id,
                file_path=file_path,
                line_range=line_range,
                diff_hunk_found=diff_hunk_found,
                word_count=word_count,
                rule_hits=rule_hits,
            )
        )
        if description:
            for variant in config.variants:
                tasks.append(
                    ScoringTask(
                        finding_index=idx,
                        variant=variant,
                        input_blocks=build_input_blocks(
                            comment_text=description,
                            variant=variant,
                            pr_title=pr_title,
                            pr_body=pr_body,
                            file_path=file_path,
                            diff_hunk=diff_hunk,
                        ),
                    )
                )

    return prepared, tasks


def _default_http_post(
    url: str, headers: dict[str, str], payload: bytes, timeout: float
) -> HttpResult:
    if urllib.parse.urlparse(url).scheme != "https":
        raise ValueError(f"Refusing non-HTTPS endpoint: {url!r}")

    request = urllib.request.Request(url, data=payload, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:  # nosec B310
            return HttpResult(
                http_status=response.status,
                body=response.read().decode("utf-8", errors="replace"),
            )
    except urllib.error.HTTPError as exc:
        try:
            body = exc.read().decode("utf-8", errors="replace")[:2000]
        except (OSError, http.client.HTTPException):
            body = ""
        return HttpResult(
            http_status=exc.code,
            body=body,
            retry_after=exc.headers.get("Retry-After") if exc.headers else None,
        )
    except TimeoutError:
        return HttpResult(http_status=None, body="", timed_out=True)
    except urllib.error.URLError as exc:
        if isinstance(exc.reason, TimeoutError):
            return HttpResult(http_status=None, body="", timed_out=True)
        return HttpResult(
            http_status=None,
            body="",
            network_error=_safe_exception_code(exc.reason),
        )
    except (OSError, http.client.HTTPException, ValueError) as exc:
        return HttpResult(
            http_status=None,
            body="",
            network_error=_safe_exception_code(exc),
        )


def _extract_http_error_fields(body: str) -> tuple[str, str, str]:
    try:
        parsed = json.loads(body)
    except json.JSONDecodeError:
        return "", "", body[:500]
    err_obj = parsed.get("error") if isinstance(parsed, dict) else None
    if not isinstance(err_obj, dict):
        return "", "", body[:500]
    return (
        str(err_obj.get("code") or ""),
        str(err_obj.get("status") or ""),
        str(err_obj.get("message") or ""),
    )


def _is_key_rejected(http_status: int, status: str, message: str) -> bool:
    if http_status in (401, 403):
        return True
    if http_status != 400:
        return False
    combined = f"{status} {message}".lower()
    return any(marker in combined for marker in _KEY_REJECTED_MARKERS)


def _parse_retry_after(value: str | None) -> float | None:
    if not value:
        return None
    try:
        seconds = float(value.strip())
    except ValueError:
        return None
    return seconds if math.isfinite(seconds) and seconds >= 0 else None


def _extract_question_answer(
    answers: dict[str, Any], question: QuestionSpec
) -> tuple[float | None, str | None]:
    entry = answers.get(question.question_id)
    if not isinstance(entry, dict):
        return None, f"missing_question:{question.question_id}"
    if question.question_type == QuestionType.SCORE:
        levels = question.score_levels
        if levels is None or levels < 2:
            return None, f"invalid_score:{question.question_id}"
        max_score = float(levels - 1)
        raw_score = entry.get("score")
        if (
            isinstance(raw_score, bool)
            or not isinstance(raw_score, (int, float))
            or not math.isfinite(float(raw_score))
            or not 0.0 <= float(raw_score) <= max_score
        ):
            return None, f"invalid_score:{question.question_id}"
        return float(raw_score) / max_score, None
    noul = entry.get("noul")
    if not _is_valid_probability(noul):
        return None, f"invalid_noul:{question.question_id}"
    return float(noul), None


def _extract_choice_answer(
    answers: dict[str, Any], question: QuestionSpec
) -> tuple[str | None, str | None]:
    entry = answers.get(question.question_id)
    if not isinstance(entry, dict):
        return None, f"missing_question:{question.question_id}"
    choice = entry.get("choice")
    if not isinstance(choice, str) or choice not in question.options:
        return None, f"invalid_choice:{question.question_id}"
    return choice, None


def _parse_success_response(
    raw_body: str,
    *,
    variant: InputVariant,
    config: ScorecardConfig,
    latency_ms: int,
) -> CallOutcome:
    try:
        payload = json.loads(raw_body)
    except json.JSONDecodeError:
        return CallOutcome(
            status=CallStatus.MALFORMED_RESPONSE,
            latency_ms=latency_ms,
            http_status=200,
            detail="invalid_json",
        )

    if not isinstance(payload, dict):
        return CallOutcome(
            status=CallStatus.MALFORMED_RESPONSE,
            latency_ms=latency_ms,
            http_status=200,
            detail="non_object_response",
        )

    usage = payload.get("usage")
    raw_tokens = usage.get("total_input_tokens", 0) if isinstance(usage, dict) else 0
    input_tokens = (
        raw_tokens
        if isinstance(raw_tokens, int)
        and not isinstance(raw_tokens, bool)
        and raw_tokens >= 0
        else 0
    )

    prompt_feedback = payload.get("prompt_feedback")
    if isinstance(prompt_feedback, dict):
        block_reason = prompt_feedback.get("block_reason")
        if isinstance(block_reason, str) and block_reason.strip():
            return CallOutcome(
                status=CallStatus.BLOCKED,
                input_tokens=input_tokens,
                latency_ms=latency_ms,
                http_status=200,
                detail=block_reason.strip().lower(),
            )

    answers = payload.get("answers")
    if not isinstance(answers, dict):
        return CallOutcome(
            status=CallStatus.MALFORMED_RESPONSE,
            input_tokens=input_tokens,
            latency_ms=latency_ms,
            http_status=200,
            detail="missing_answers",
        )

    parsed: dict[str, float] = {}
    choices: dict[str, str] = {}
    for question in config.questions_for(variant):
        val: float | str | None
        if question.question_type == QuestionType.CHOICE:
            val, err_detail = _extract_choice_answer(answers, question)
        else:
            val, err_detail = _extract_question_answer(answers, question)
        if val is None:
            return CallOutcome(
                status=CallStatus.MALFORMED_RESPONSE,
                input_tokens=input_tokens,
                latency_ms=latency_ms,
                http_status=200,
                detail=err_detail,
            )
        if isinstance(val, str):
            choices[question.question_id] = val
        else:
            parsed[question.question_id] = val

    return CallOutcome(
        status=CallStatus.OK,
        answers=parsed,
        choices=choices,
        input_tokens=input_tokens,
        latency_ms=latency_ms,
        http_status=200,
    )


def call_decisions_api(
    *,
    input_blocks: list[dict[str, str]],
    variant: InputVariant,
    config: ScorecardConfig,
    api_key: str,
    request_timeout: float,
    deadline: float,
    abort_key_rejected: threading.Event,
    http_post: HttpPostFn | None = None,
) -> CallOutcome:
    """Execute one Decisions API call with bounded retry and budget control."""
    post_fn = _default_http_post if http_post is None else http_post
    if abort_key_rejected.is_set():
        return CallOutcome(status=CallStatus.SKIPPED, detail="key_rejected")

    api_questions = config.api_questions(variant)
    if not api_questions:
        return CallOutcome(status=CallStatus.SKIPPED, detail="no_questions_for_variant")

    request_body = json.dumps(
        _sanitize_json_value(
            {
                "model": config.model,
                "input": input_blocks,
                "questions": api_questions,
            }
        ),
        ensure_ascii=False,
        allow_nan=False,
    ).encode("utf-8", errors="replace")
    headers = {"Content-Type": "application/json", "x-goog-api-key": api_key}
    last_outcome = CallOutcome(
        status=CallStatus.BUDGET_EXHAUSTED, detail="budget_exhausted"
    )

    for attempt in range(MAX_ATTEMPTS):
        if abort_key_rejected.is_set():
            return CallOutcome(status=CallStatus.SKIPPED, detail="key_rejected")

        remaining = deadline - time.monotonic()
        if remaining <= 0.5:
            return last_outcome

        started = time.monotonic()
        http_res = post_fn(
            config.endpoint, headers, request_body, min(request_timeout, remaining)
        )
        latency_ms = int((time.monotonic() - started) * 1000)

        if http_res.http_status == 200:
            return _parse_success_response(
                http_res.body,
                variant=variant,
                config=config,
                latency_ms=latency_ms,
            )

        if http_res.http_status is not None:
            code, err_status, message = _extract_http_error_fields(http_res.body)
            if http_res.http_status == 400 and code.lower() in _BLOCK_ERROR_CODES:
                return CallOutcome(
                    status=CallStatus.BLOCKED,
                    latency_ms=latency_ms,
                    http_status=400,
                    detail=code.lower(),
                )
            if _is_key_rejected(http_res.http_status, err_status, message):
                abort_key_rejected.set()
                return CallOutcome(
                    status=CallStatus.KEY_REJECTED,
                    latency_ms=latency_ms,
                    http_status=http_res.http_status,
                    detail="key_rejected",
                )

            retryable = http_res.http_status == 429 or http_res.http_status >= 500
            last_outcome = CallOutcome(
                status=(
                    CallStatus.THROTTLED
                    if http_res.http_status == 429
                    else CallStatus.ERROR
                ),
                latency_ms=latency_ms,
                http_status=http_res.http_status,
                detail=_redact_secret(code or err_status or "http_error", api_key)[
                    :120
                ],
            )
            if not retryable:
                return last_outcome
        elif http_res.timed_out:
            last_outcome = CallOutcome(
                status=CallStatus.TIMEOUT, latency_ms=latency_ms, detail="timeout"
            )
        else:
            last_outcome = CallOutcome(
                status=CallStatus.ERROR,
                latency_ms=latency_ms,
                detail=_redact_secret(
                    http_res.network_error or "network_error", api_key
                )[:120],
            )

        if attempt + 1 >= MAX_ATTEMPTS:
            return last_outcome

        wait = min(8.0, float(2**attempt)) + _SYSTEM_RNG.uniform(0.0, 0.5)
        retry_after = _parse_retry_after(http_res.retry_after)
        if retry_after is not None:
            wait = max(wait, retry_after)

        if (deadline - time.monotonic()) - wait < 1.0:
            return last_outcome

        if abort_key_rejected.wait(timeout=wait):
            return CallOutcome(
                status=CallStatus.SKIPPED, latency_ms=latency_ms, detail="key_rejected"
            )

    return last_outcome


def _load_findings(
    path: Path, *, secret: str = ""
) -> tuple[list[dict[str, Any]] | None, str | None, str | None]:
    if not path.exists():
        err_code = "file_not_found_error"
        logger.warning(
            "Surviving findings file does not exist for shadow scoring: %s",
            path,
            extra={"path": str(path), "error_type": err_code},
        )
        return None, err_code, f"{err_code}: surviving findings file does not exist"
    try:
        payload = json.loads(path.read_text(encoding="utf-8", errors="replace"))
    except (OSError, ValueError) as exc:
        err_code = _safe_exception_code(exc)
        err_detail = _format_error_detail(exc, secret=secret)
        logger.warning(
            "Surviving findings file unreadable or invalid JSON for shadow scoring: %s (%s)",
            path,
            err_code,
            extra={"path": str(path), "error_type": err_code},
        )
        return None, err_code, err_detail
    if not isinstance(payload, dict) or not isinstance(payload.get("findings"), list):
        err_code = "missing_findings_list"
        logger.warning(
            "Surviving findings missing `findings` list for shadow scoring: %s",
            path,
            extra={"path": str(path), "error_type": err_code},
        )
        return (
            None,
            err_code,
            f"{err_code}: surviving findings JSON missing 'findings' list",
        )
    return (
        [entry for entry in payload["findings"] if isinstance(entry, dict)],
        None,
        None,
    )


def _load_pr_summary(path: Path) -> tuple[str, str, bool]:
    if not path.exists():
        err_code = "file_not_found_error"
        logger.warning(
            "PR summary file does not exist for shadow scoring: %s",
            path,
            extra={"path": str(path), "error_type": err_code},
        )
        return "", "", False
    try:
        payload = json.loads(path.read_text(encoding="utf-8", errors="replace"))
    except (OSError, ValueError) as exc:
        err_code = _safe_exception_code(exc)
        logger.warning(
            "PR summary file unreadable or invalid JSON for shadow scoring: %s (%s)",
            path,
            err_code,
            extra={"path": str(path), "error_type": err_code},
        )
        return "", "", False
    if not isinstance(payload, dict):
        err_code = "invalid_pr_summary_root"
        logger.warning(
            "PR summary JSON root is not an object for shadow scoring: %s",
            path,
            extra={"path": str(path), "error_type": err_code},
        )
        return "", "", False
    title = payload.get("title")
    body = payload.get("body")
    return (
        _sanitize_surrogates(title) if isinstance(title, str) else "",
        _sanitize_surrogates(body) if isinstance(body, str) else "",
        True,
    )


def _load_diff_hunks(path: Path) -> dict[str, list[DiffHunk]]:
    if not path.exists():
        err_code = "file_not_found_error"
        logger.warning(
            "PR diff file does not exist for shadow scoring: %s",
            path,
            extra={"path": str(path), "error_type": err_code},
        )
        return {}
    try:
        return parse_diff_hunks(
            _sanitize_surrogates(path.read_text(encoding="utf-8", errors="replace"))
        )
    except OSError as exc:
        err_code = _safe_exception_code(exc)
        logger.warning(
            "PR diff file unreadable for shadow scoring: %s (%s)",
            path,
            err_code,
            extra={"path": str(path), "error_type": err_code},
        )
        return {}


def _serialize_variant_artifact(outcome: CallOutcome) -> dict[str, Any]:
    record: dict[str, Any] = {
        "call_status": outcome.status.value,
        "answers": {k: round(v, 6) for k, v in outcome.answers.items()},
        "input_tokens": outcome.input_tokens,
        "latency_ms": outcome.latency_ms,
        "http_status": outcome.http_status,
    }
    if outcome.choices:
        record["choices"] = dict(outcome.choices)
    if outcome.detail:
        record["detail"] = outcome.detail
    return record


def _serialize_variant_compact(outcome: CallOutcome) -> dict[str, Any]:
    record: dict[str, Any] = {
        "status": outcome.status.value,
        "tokens": outcome.input_tokens,
        "latency_ms": outcome.latency_ms,
    }
    if outcome.http_status is not None and outcome.status != CallStatus.OK:
        record["http_status"] = outcome.http_status
    if outcome.detail:
        record["detail"] = outcome.detail
    return record


def _write_artifact(path: Path, payload: dict[str, Any]) -> bool:
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(
            json.dumps(
                _sanitize_json_value(payload),
                indent=2,
                ensure_ascii=False,
                allow_nan=False,
            )
            + "\n",
            encoding="utf-8",
            errors="replace",
        )
    except (OSError, UnicodeError, TypeError, ValueError) as exc:
        err_code = _safe_exception_code(exc)
        logger.warning(
            "Failed to write shadow decision scores artifact %s (%s)",
            path,
            err_code,
            extra={"scores_out": str(path), "error_type": err_code},
        )
        return True
    return False


def _enforce_stdout_budget(summary: dict[str, Any]) -> dict[str, Any]:
    sanitized = _sanitize_json_value(summary)
    encoded = json.dumps(sanitized, ensure_ascii=True, allow_nan=False).encode("ascii")
    if len(encoded) <= MAX_STDOUT_BYTES:
        return sanitized

    trimmed = dict(sanitized)
    scores_list = list(sanitized["finding_scores"])
    trimmed["finding_scores"] = scores_list
    trimmed["scores_truncated"] = True

    while scores_list:
        scores_list.pop()
        encoded = json.dumps(trimmed, ensure_ascii=True, allow_nan=False).encode(
            "ascii"
        )
        if len(encoded) <= MAX_STDOUT_BYTES:
            return trimmed
    return trimmed


def _execute_scoring_tasks(
    tasks: list[ScoringTask],
    *,
    config: ScorecardConfig,
    api_key: str,
    request_timeout: float,
    deadline: float,
    max_workers: int,
    http_post: HttpPostFn | None,
) -> tuple[dict[tuple[int, InputVariant], CallOutcome], bool]:
    abort_key_rejected = threading.Event()
    outcomes: dict[tuple[int, InputVariant], CallOutcome] = {}
    if not tasks:
        return outcomes, False

    def _run_one(task: ScoringTask) -> tuple[tuple[int, InputVariant], CallOutcome]:
        try:
            outcome = call_decisions_api(
                input_blocks=task.input_blocks,
                variant=task.variant,
                config=config,
                api_key=api_key,
                request_timeout=request_timeout,
                deadline=deadline,
                abort_key_rejected=abort_key_rejected,
                http_post=http_post,
            )
        except Exception as exc:  # noqa: BLE001 - worker must never abort pool
            outcome = CallOutcome(
                status=CallStatus.INTERNAL_ERROR,
                detail=f"unexpected_{_safe_exception_code(exc)}",
            )
        return (task.finding_index, task.variant), outcome

    # Probe synchronously with the first call so a rejected key aborts before
    # fanning out parallel requests.
    first_key, first_outcome = _run_one(tasks[0])
    outcomes[first_key] = first_outcome
    remaining = tasks[1:]
    if remaining and abort_key_rejected.is_set():
        for task in remaining:
            outcomes[(task.finding_index, task.variant)] = CallOutcome(
                status=CallStatus.SKIPPED, detail="key_rejected"
            )
    elif remaining:
        with ThreadPoolExecutor(max_workers=min(max_workers, len(remaining))) as pool:
            for key, outcome in pool.map(_run_one, remaining):
                outcomes[key] = outcome

    return outcomes, abort_key_rejected.is_set()


def _action_count_fields(counts: dict[FindingAction, int]) -> dict[str, int]:
    return {
        f"actions_{action.value}": counts.get(action, 0) for action in FindingAction
    }


def _zero_counters(elapsed_ms: int) -> dict[str, Any]:
    return {
        "findings_total": 0,
        "findings_scored": 0,
        "findings_not_scored_budget": 0,
        "calls_succeeded": 0,
        "calls_failed": 0,
        "calls_budget_exhausted": 0,
        "total_input_tokens": 0,
        **_action_count_fields({}),
        "findings_with_action": 0,
        "latency_ms_median": None,
        "latency_ms_max": None,
        "elapsed_ms": elapsed_ms,
    }


def _empty_summary(
    *,
    status: ScoringStatus,
    model: str = "",
    schema_version: int | None = None,
    elapsed_ms: int = 0,
    artifact_write_failed: bool = False,
    scoring_skip_reason: SkipReason | None = None,
    error_type: str | None = None,
) -> dict[str, Any]:
    return {
        "scoring_status": status.value,
        "scoring_skip_reason": (
            scoring_skip_reason.value if scoring_skip_reason is not None else None
        ),
        "error_type": error_type or None,
        "model": model,
        "schema_version": schema_version,
        **_zero_counters(elapsed_ms),
        "artifact_write_failed": artifact_write_failed,
        "scores_truncated": False,
        "finding_scores": [],
    }


def score_findings(
    *,
    surviving_findings_path: Path,
    pr_summary_path: Path,
    pr_diff_path: Path,
    scores_out_path: Path,
    questions_config_path: Path = DEFAULT_QUESTIONS_CONFIG,
    api_key: str | None = None,
    request_timeout: float = DEFAULT_REQUEST_TIMEOUT_SECONDS,
    total_budget: float = DEFAULT_TOTAL_BUDGET_SECONDS,
    max_workers: int = DEFAULT_MAX_WORKERS,
    max_findings: int = DEFAULT_MAX_FINDINGS,
    http_post: HttpPostFn | None = None,
) -> dict[str, Any]:
    """Run shadow scoring and return the orchestrator stdout summary dict."""
    started = time.monotonic()
    resolved_key = (
        os.environ.get(GEMINI_API_KEY_ENV, "") if api_key is None else api_key
    ).strip()

    try:
        config = load_scorecard_config(questions_config_path)
    except (OSError, ValueError, KeyError) as exc:
        err_code = _safe_exception_code(exc)
        err_detail = _format_error_detail(exc, secret=resolved_key)
        logger.warning(
            "Failed to load shadow decision questions config %s (%s)",
            questions_config_path,
            err_detail,
            extra={
                "questions_config": str(questions_config_path),
                "error_type": err_code,
            },
        )
        return _finish_skip(
            status=ScoringStatus.SKIPPED_INVALID_INPUT,
            model="",
            scores_out_path=scores_out_path,
            started=started,
            reason=SkipReason.INVALID_QUESTIONS_CONFIG,
            error_type=err_code,
            error_detail=err_detail,
        )

    if not resolved_key:
        logger.info(
            "Shadow decision scoring skipped: GEMINI_API_KEY is not set.",
            extra={"scoring_status": ScoringStatus.SKIPPED_MISSING_KEY.value},
        )
        return _finish_skip(
            status=ScoringStatus.SKIPPED_MISSING_KEY,
            model=config.model,
            scores_out_path=scores_out_path,
            started=started,
            reason=SkipReason.MISSING_API_KEY,
            schema_version=config.schema_version,
        )

    findings, findings_err_type, findings_err_detail = _load_findings(
        surviving_findings_path, secret=resolved_key
    )
    if findings is None:
        return _finish_skip(
            status=ScoringStatus.SKIPPED_INVALID_INPUT,
            model=config.model,
            scores_out_path=scores_out_path,
            started=started,
            reason=SkipReason.INVALID_SURVIVING_FINDINGS,
            schema_version=config.schema_version,
            error_type=findings_err_type,
            error_detail=findings_err_detail,
        )

    if not findings:
        logger.info(
            "Shadow decision scoring skipped: 0 surviving findings.",
            extra={"scoring_status": ScoringStatus.SKIPPED_NO_FINDINGS.value},
        )
        return _finish_skip(
            status=ScoringStatus.SKIPPED_NO_FINDINGS,
            model=config.model,
            scores_out_path=scores_out_path,
            started=started,
            reason=SkipReason.NO_FINDINGS,
            schema_version=config.schema_version,
        )

    pr_title, pr_body, pr_summary_loaded = _load_pr_summary(pr_summary_path)
    hunks_by_file = _load_diff_hunks(pr_diff_path)
    safe_max_findings = max(0, max_findings)
    capped_findings = findings[:safe_max_findings]
    was_capped = len(findings) > safe_max_findings

    prepared, tasks = _prepare_findings_and_tasks(
        capped_findings,
        pr_title=pr_title,
        pr_body=pr_body,
        hunks_by_file=hunks_by_file,
        config=config,
    )
    outcomes, key_rejected = _execute_scoring_tasks(
        tasks,
        config=config,
        api_key=resolved_key,
        request_timeout=max(1.0, request_timeout),
        deadline=started + max(1.0, total_budget),
        max_workers=max(1, max_workers),
        http_post=http_post,
    )

    empty_outcome = CallOutcome(status=CallStatus.SKIPPED, detail="empty_description")
    variants = config.variants
    artifact_findings: list[dict[str, Any]] = []
    compact_findings: list[dict[str, Any]] = []
    findings_scored = 0
    findings_not_scored_budget = 0
    calls_succeeded = 0
    calls_failed = 0
    calls_budget_exhausted = 0
    total_input_tokens = 0
    ok_latencies: list[int] = []
    action_counts = dict.fromkeys(FindingAction, 0)
    findings_with_action = 0
    has_choice_questions = any(
        q.question_type == QuestionType.CHOICE for q in config.questions
    )
    choice_counts: dict[str, dict[str, int]] = {}

    for idx, meta in enumerate(prepared):
        per_variant = {
            variant: outcomes.get((idx, variant), empty_outcome) for variant in variants
        }
        calls = tuple(per_variant.values())

        if any(o.status == CallStatus.OK for o in calls):
            findings_scored += 1
        elif any(o.status == CallStatus.BUDGET_EXHAUSTED for o in calls) and all(
            o.status in (CallStatus.BUDGET_EXHAUSTED, CallStatus.SKIPPED) for o in calls
        ):
            findings_not_scored_budget += 1

        answers: dict[str, float] = {}
        choices: dict[str, str] = {}
        for outcome in calls:
            total_input_tokens += outcome.input_tokens
            if outcome.status == CallStatus.OK:
                calls_succeeded += 1
                ok_latencies.append(outcome.latency_ms)
                answers.update(outcome.answers)
                choices.update(outcome.choices)
            elif outcome.status == CallStatus.BUDGET_EXHAUSTED:
                calls_budget_exhausted += 1
            elif not (
                outcome.status == CallStatus.SKIPPED
                and outcome.detail != "key_rejected"
            ):
                calls_failed += 1

        actions = decide_actions(answers, config)
        for action in actions:
            action_counts[FindingAction(action)] += 1
        if actions:
            findings_with_action += 1

        base_meta = {
            "id": meta.finding_id,
            "skill_id": meta.skill_id,
            "file_path": meta.file_path,
            "line_range": meta.line_range,
            "diff_hunk_found": meta.diff_hunk_found,
            "word_count": meta.word_count,
            "rule_hits": list(meta.rule_hits),
            "actions": list(actions),
        }
        if has_choice_questions:
            # Keyed by question ID, e.g. {"finding_type": "edge_case"}; empty
            # when the call failed. Omitted for question sets with no `choice`
            # question so their records keep the same shape as before.
            base_meta["choices"] = dict(choices)
            for question_id, option in choices.items():
                per_question = choice_counts.setdefault(question_id, {})
                per_question[option] = per_question.get(option, 0) + 1
        artifact_findings.append(
            {
                **base_meta,
                "answers": {k: round(v, 6) for k, v in answers.items()},
                "calls": {
                    variant.value: _serialize_variant_artifact(outcome)
                    for variant, outcome in per_variant.items()
                },
            }
        )
        compact_findings.append(
            {
                **base_meta,
                "answers": {k: round(v, 4) for k, v in answers.items()},
                "calls": {
                    variant.value: _serialize_variant_compact(outcome)
                    for variant, outcome in per_variant.items()
                },
            }
        )

    scoring_skip_reason: SkipReason | None = None
    if calls_succeeded == 0 and key_rejected:
        overall_status = ScoringStatus.SKIPPED_KEY_REJECTED
        scoring_skip_reason = SkipReason.KEY_REJECTED
        calls_failed = 0
        calls_budget_exhausted = 0
        findings_not_scored_budget = 0
    elif not tasks:
        overall_status = ScoringStatus.SKIPPED_NO_FINDINGS
        scoring_skip_reason = SkipReason.NO_FINDINGS
    elif (
        calls_succeeded > 0
        and calls_failed == 0
        and calls_budget_exhausted == 0
        and not key_rejected
        and not was_capped
    ):
        overall_status = ScoringStatus.SCORED
    elif calls_succeeded > 0:
        overall_status = ScoringStatus.PARTIAL
    elif calls_failed == 0 and calls_budget_exhausted > 0:
        overall_status = ScoringStatus.BUDGET_EXHAUSTED
    else:
        overall_status = ScoringStatus.FAILED

    elapsed_ms = int((time.monotonic() - started) * 1000)
    counters: dict[str, Any] = {
        "findings_total": len(findings),
        "findings_scored": findings_scored,
        "findings_not_scored_budget": findings_not_scored_budget,
        "calls_succeeded": calls_succeeded,
        "calls_failed": calls_failed,
        "calls_budget_exhausted": calls_budget_exhausted,
        "total_input_tokens": total_input_tokens,
        **_action_count_fields(action_counts),
        "findings_with_action": findings_with_action,
        "latency_ms_median": (
            int(statistics.median(ok_latencies)) if ok_latencies else None
        ),
        "latency_ms_max": max(ok_latencies) if ok_latencies else None,
        "elapsed_ms": elapsed_ms,
    }
    artifact_payload: dict[str, Any] = {
        "schema_version": config.schema_version,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "model": config.model,
        "questions": {
            q.question_id: {
                "input": q.variant.value,
                "type": q.question_type.value,
                "action": q.action.value if q.action is not None else None,
                "threshold": q.threshold,
            }
            for q in config.questions
        },
        "scoring_status": overall_status.value,
        "pr_summary_loaded": pr_summary_loaded,
        "findings_evaluated": len(capped_findings),
        **counters,
        "findings": artifact_findings,
    }
    if has_choice_questions:
        artifact_payload["choice_counts"] = choice_counts
    if scoring_skip_reason is not None:
        artifact_payload["reason"] = scoring_skip_reason.value
    artifact_write_failed = _write_artifact(scores_out_path, artifact_payload)

    # Keep log wording plain and free of rate-limit error-context patterns so
    # Buildkite's log scanner never miscounts Gemini throttling as Cursor limits.
    if overall_status == ScoringStatus.SKIPPED_KEY_REJECTED:
        logger.info(
            "Shadow decision scoring skipped: GEMINI_API_KEY was rejected by the endpoint.",
            extra={
                "scoring_status": overall_status.value,
                "findings_total": len(findings),
                "elapsed_ms": elapsed_ms,
            },
        )
    else:
        logger.info(
            "Shadow decision scoring complete: status=%s %s",
            overall_status.value,
            " ".join(f"{k}={v}" for k, v in counters.items()),
            extra={
                "scoring_status": overall_status.value,
                "model": config.model,
                "schema_version": config.schema_version,
                **counters,
                "scores_out": str(scores_out_path),
            },
        )
        for question_id, per_question in sorted(choice_counts.items()):
            logger.info(
                "Shadow decision choices: question=%s %s",
                question_id,
                " ".join(f"{k}={v}" for k, v in sorted(per_question.items())),
                extra={"question_id": question_id, "choice_counts": per_question},
            )

    return _enforce_stdout_budget(
        {
            "scoring_status": overall_status.value,
            "scoring_skip_reason": (
                scoring_skip_reason.value if scoring_skip_reason is not None else None
            ),
            "error_type": None,
            "model": config.model,
            "schema_version": config.schema_version,
            **counters,
            "artifact_write_failed": artifact_write_failed,
            "scores_truncated": False,
            "finding_scores": (
                []
                if overall_status == ScoringStatus.SKIPPED_KEY_REJECTED
                else compact_findings
            ),
        }
    )


def _finish_skip(
    *,
    status: ScoringStatus,
    model: str,
    scores_out_path: Path,
    started: float,
    reason: SkipReason,
    schema_version: int | None = None,
    error_type: str | None = None,
    error_detail: str | None = None,
) -> dict[str, Any]:
    elapsed_ms = int((time.monotonic() - started) * 1000)
    artifact_payload: dict[str, Any] = {
        "schema_version": schema_version,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "model": model,
        "scoring_status": status.value,
        "reason": reason.value,
        "findings_evaluated": 0,
        **_zero_counters(elapsed_ms),
        "findings": [],
    }
    if error_type:
        artifact_payload["error_type"] = error_type
    if error_detail:
        artifact_payload["error_detail"] = error_detail
    artifact_write_failed = _write_artifact(scores_out_path, artifact_payload)
    return _empty_summary(
        status=status,
        model=model,
        schema_version=schema_version,
        elapsed_ms=elapsed_ms,
        artifact_write_failed=artifact_write_failed,
        scoring_skip_reason=reason,
        error_type=error_type,
    )


def _parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description=(
            "Shadow-score surviving findings with gemini-decision-1 using "
            "configured decision questions."
        ),
    )
    parser.add_argument("--surviving-findings", required=True, type=Path)
    parser.add_argument("--pr-summary", required=True, type=Path)
    parser.add_argument("--pr-diff", required=True, type=Path)
    parser.add_argument("--scores-out", required=True, type=Path)
    parser.add_argument(
        "--question-set",
        choices=sorted(QUESTION_SETS),
        default="scorecard",
        help="Vendored question set to ask. Ignored when --questions-config is set.",
    )
    parser.add_argument("--questions-config", type=Path, default=None)
    parser.add_argument(
        "--request-timeout", type=float, default=DEFAULT_REQUEST_TIMEOUT_SECONDS
    )
    parser.add_argument(
        "--total-budget", type=float, default=DEFAULT_TOTAL_BUDGET_SECONDS
    )
    parser.add_argument("--max-workers", type=int, default=DEFAULT_MAX_WORKERS)
    parser.add_argument("--max-findings", type=int, default=DEFAULT_MAX_FINDINGS)
    return parser.parse_args(argv)


def _emit_stdout_json(summary: dict[str, Any]) -> None:
    # ASCII encoding guarantees stdout never fails on lone surrogates or C locales.
    sys.stdout.write(
        json.dumps(_sanitize_json_value(summary), ensure_ascii=True, allow_nan=False)
        + "\n"
    )


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    try:
        args = _parse_args(argv)
        summary = score_findings(
            surviving_findings_path=args.surviving_findings,
            pr_summary_path=args.pr_summary,
            pr_diff_path=args.pr_diff,
            scores_out_path=args.scores_out,
            questions_config_path=(
                args.questions_config
                if args.questions_config is not None
                else QUESTION_SETS[args.question_set]
            ),
            request_timeout=args.request_timeout,
            total_budget=args.total_budget,
            max_workers=args.max_workers,
            max_findings=args.max_findings,
        )
    except Exception as exc:  # noqa: BLE001 - shadow step must always exit 0
        # Log only the exception type name: no traceback, no raw message text,
        # no key, and no RateLimitScanner error context.
        err_code = _safe_exception_code(exc)
        logger.info(
            "Shadow decision scoring aborted due to internal failure (%s).",
            err_code,
            extra={
                "scoring_status": ScoringStatus.FAILED.value,
                "error_type": err_code,
            },
        )
        summary = _empty_summary(
            status=ScoringStatus.FAILED,
            error_type=err_code,
        )
    _emit_stdout_json(summary)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
