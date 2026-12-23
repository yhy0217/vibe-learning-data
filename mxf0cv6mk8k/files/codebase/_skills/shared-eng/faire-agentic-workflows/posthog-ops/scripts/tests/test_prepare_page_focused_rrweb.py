"""Unit tests for posthog-ops/scripts/prepare_page_focused_rrweb.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "prepare_page_focused_rrweb.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("prepare_page_focused_rrweb", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


def test_multi_visit_spans_first_entry_to_last_match() -> None:
    module = _load_module()
    first = 1_700_000_100_000
    mid_off = first + 200_000
    second = first + 400_000
    last = second + 50_000
    events = [
        {
            "event": "$pageview",
            "timestamp": first,
            "properties": {"$pathname": "/welcome/r/a"},
        },
        {
            "event": "$pageview",
            "timestamp": mid_off,
            "properties": {"$pathname": "/shop"},
        },
        {
            "event": "$pageview",
            "timestamp": second,
            "properties": {"$pathname": "/welcome/r/b"},
        },
        {
            "event": "$autocapture",
            "timestamp": last,
            "properties": {"$pathname": "/welcome/r/b"},
        },
    ]
    window = module.resolve_page_window(events, r"/welcome/r/.*")
    assert window is not None
    assert window["page_enter_ms"] == first
    assert window["page_exit_ms"] == last
    assert window["clip_start_ms"] == first - 60_000
    assert window["clip_end_ms"] == last + 60_000
    assert window["match_count"] == 3


def test_clip_retains_prior_full_snapshot_and_meta() -> None:
    module = _load_module()
    events = [
        {"type": 4, "timestamp": 1_000, "data": {"href": "https://faire.com"}},
        {"type": 2, "timestamp": 1_100, "data": {"node": {"id": 1}}},
        {"type": 3, "timestamp": 50_000, "data": {"source": 2}},
        {"type": 3, "timestamp": 120_000, "data": {"source": 2}},
        {"type": 3, "timestamp": 250_000, "data": {"source": 2}},
    ]
    clipped = module.clip_rrweb_events(
        events, clip_start_ms=100_000, clip_end_ms=200_000
    )
    assert clipped[0]["type"] == 4
    assert clipped[1]["type"] == 2
    assert [e["timestamp"] for e in clipped[2:]] == [120_000]


def test_prepare_skips_when_no_match(tmp_path: Path, capsys) -> None:
    module = _load_module()
    processed = tmp_path / "s-processed.json"
    processed.write_text(
        json.dumps(
            [
                {"type": 4, "timestamp": 1_000, "data": {}},
                {"type": 2, "timestamp": 1_100, "data": {}},
                {"type": 3, "timestamp": 2_000, "data": {}},
            ]
        ),
        encoding="utf-8",
    )
    events = tmp_path / "events.json"
    events.write_text(
        json.dumps(
            [
                {
                    "event": "$pageview",
                    "timestamp": 1_700_000_000_000,
                    "properties": {"$pathname": "/home"},
                }
            ]
        ),
        encoding="utf-8",
    )
    out = tmp_path / "clipped.json"
    code = module.main(
        [
            "--processed-json",
            str(processed),
            "--output",
            str(out),
            "--target-page",
            r"/welcome/r/.*",
            "--events-json",
            str(events),
        ]
    )
    assert code == module.SKIP_EXIT_CODE
    payload = json.loads(capsys.readouterr().out)
    assert payload["status"] == "skipped"
    assert payload["reason"] == "no_matching_target_page"
    assert not out.exists()


def test_prepare_writes_clipped_file_for_match(tmp_path: Path, capsys) -> None:
    module = _load_module()
    enter = 1_700_000_000_000
    processed = tmp_path / "s-processed.json"
    processed.write_text(
        json.dumps(
            {
                "events": [
                    {"type": 4, "timestamp": enter - 200_000, "data": {}},
                    {"type": 2, "timestamp": enter - 199_000, "data": {"node": {}}},
                    {"type": 3, "timestamp": enter - 100_000, "data": {}},
                    {"type": 3, "timestamp": enter, "data": {}},
                    {"type": 3, "timestamp": enter + 10_000, "data": {}},
                    {"type": 3, "timestamp": enter + 500_000, "data": {}},
                ]
            }
        ),
        encoding="utf-8",
    )
    events = tmp_path / "events.json"
    events.write_text(
        json.dumps(
            [
                {
                    "event": "$pageview",
                    "timestamp": enter,
                    "properties": {"$pathname": "/welcome/r/x"},
                },
                {
                    "event": "$autocapture",
                    "timestamp": enter + 10_000,
                    "properties": {"$pathname": "/welcome/r/x"},
                },
            ]
        ),
        encoding="utf-8",
    )
    out = tmp_path / "clipped.json"
    code = module.main(
        [
            "--processed-json",
            str(processed),
            "--output",
            str(out),
            "--target-page",
            r"/welcome/r/.*",
            "--events-json",
            str(events),
        ]
    )
    assert code == 0
    meta = json.loads(capsys.readouterr().out)
    assert meta["status"] == "ready"
    clipped = json.loads(out.read_text(encoding="utf-8"))
    assert isinstance(clipped["events"], list)
    assert meta["event_count_after"] < meta["event_count_before"]
    timestamps = [e["timestamp"] for e in clipped["events"] if e["type"] == 3]
    assert enter + 500_000 not in timestamps


def test_rejects_relative_window_against_epoch_rrweb() -> None:
    module = _load_module()
    rrweb = [
        {"type": 4, "timestamp": 1_700_000_000_000, "data": {}},
        {"type": 2, "timestamp": 1_700_000_000_100, "data": {}},
        {"type": 3, "timestamp": 1_700_000_060_000, "data": {}},
    ]
    try:
        module.assert_compatible_timestamp_domains(
            clip_start_ms=0,
            clip_end_ms=120_000,
            rrweb_events=rrweb,
        )
        raise AssertionError("expected TimestampDomainError")
    except module.TimestampDomainError as exc:
        assert "timestamp_domain_mismatch" in str(exc)


def test_hogql_iso_timestamps_normalize_to_epoch_ms() -> None:
    module = _load_module()
    rows = module.normalize_session_events_payload(
        {
            "columns": ["timestamp", "event", "pathname", "current_url"],
            "results": [
                [
                    "2023-11-14 22:13:20.000",
                    "$pageview",
                    "/welcome/r/personal",
                    "https://www.faire.com/welcome/r/personal",
                ],
                [
                    "2023-11-14 22:14:20.000",
                    "$autocapture",
                    "/welcome/r/personal",
                    "https://www.faire.com/welcome/r/personal",
                ],
            ],
        }
    )
    window = module.resolve_page_window(rows, r"/welcome/r/.*")
    assert window is not None
    assert window["page_enter_ms"] == 1_700_000_000_000
    assert window["page_exit_ms"] == 1_700_000_060_000
    assert module._looks_like_epoch_ms(window["page_enter_ms"])
