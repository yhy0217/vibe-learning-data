"""Tests for the PostHog session reviewer profile DAG and page-focus contract."""

from __future__ import annotations

from pathlib import Path
from typing import Any

import yaml
from jinja2 import Environment

_PROFILE_PATH = Path(__file__).resolve().parents[2] / "posthog_session_reviewer.yaml"
CANONICAL_OUTPUT_DIR = "/tmp/posthog_sessions"


def _load_profile() -> dict[str, Any]:
    return yaml.safe_load(_PROFILE_PATH.read_text(encoding="utf-8"))


def _load_operations() -> dict[str, Any]:
    return _load_profile()["operations"]


def _render(template: str, **context: Any) -> str:
    return Environment().from_string(template).render(**context)


def test_output_dir_defaults_and_null_jinja_rendering() -> None:
    props = _load_profile()["input_schema"]["properties"]
    assert props["output_dir"]["default"] == CANONICAL_OUTPUT_DIR

    args = _load_operations()["normalize_video_batch"]["args"]
    rendered_batch = _render(args["batch-json"], output_dir=None)
    rendered_dir = _render(args["output-dir"], output_dir=None)
    assert rendered_batch == f"{CANONICAL_OUTPUT_DIR}/build_videos_batch.json"
    assert rendered_dir == CANONICAL_OUTPUT_DIR


def test_parse_request_enables_page_focus_with_explicit_session_ids() -> None:
    prompt = _load_operations()["parse_request"]["prompt"]
    assert "Still run STEP 3 for page focus" in prompt
    assert "ALWAYS runs, including explicit_ids" in prompt
    assert "Skip STEP 1, STEP 2, and STEP 3" not in prompt

    rendered = _render(
        prompt,
        request="Analyze signup friction",
        playlist=None,
        target_page=r"/welcome/r/.*",
        session_ids='["s1","s2"]',
    )
    assert 'Target page explicitly provided: "/welcome/r/.*"' in rendered
    assert "even when request_type is explicit_ids" in rendered
    assert "Any playlist input is" in rendered
    assert "ignored when session_ids are provided" in rendered


def test_parse_request_skips_url_scan_for_hogql_without_explicit_target_page() -> None:
    prompt = _load_operations()["parse_request"]["prompt"]
    assert "request_type is not hogql" in prompt
    assert "For hogql mode, skip URL scanning" in prompt


def test_build_videos_page_focus_workflow_contract() -> None:
    """Compact contract: HogQL materialize → clip script → skip on no match."""
    prompt = _load_operations()["build_videos"]["prompt"]
    rendered = _render(
        prompt,
        output_dir=None,
        video_limit=8,
        video_duration_strategy="short",
        search_sessions={"session_ids": ["abc"]},
        parse_request={
            "page_focused": True,
            "target_page": r"/welcome/r/.*",
        },
    )

    assert "Materialize analytics events for page timing (REQUIRED before clip)" in (
        rendered
    )
    assert "posthog-official:execute-sql" in rendered
    assert "context" in rendered
    assert "LIMIT 500" in rendered
    assert "returns zero rows" in rendered
    assert "without the" in rendered
    assert "500 rows" in rendered
    assert f"{CANONICAL_OUTPUT_DIR}/{{id}}-events.json" in rendered
    assert "prepare_page_focused_rrweb.py" in rendered
    assert "--events-json" in rendered
    assert "status=skipped" in rendered
    assert "Do NOT rrvideo the full" in rendered
    assert "timestamp_domain_mismatch" in rendered

    materialize_idx = rendered.index("Materialize analytics events")
    prepare_idx = rendered.index("prepare_page_focused_rrweb.py")
    assert materialize_idx < prepare_idx


def test_build_videos_replay_availability_hogql_contract() -> None:
    """build_videos must embed replay validation HogQL (no invented SQL)."""
    prompt = _load_operations()["build_videos"]["prompt"]
    rendered = _render(
        prompt,
        output_dir=None,
        video_limit=8,
        video_duration_strategy="short",
        search_sessions={"session_ids": ["abc", "def"]},
        parse_request={"page_focused": False, "target_page": None},
    )
    assert "FROM raw_session_replay_events" in rendered
    assert "max_last_timestamp < now() - INTERVAL 6 HOUR" in rendered
    assert "Only keep session IDs returned" in rendered
    assert "status=skipped (too" in rendered and "no replay data)" in rendered
