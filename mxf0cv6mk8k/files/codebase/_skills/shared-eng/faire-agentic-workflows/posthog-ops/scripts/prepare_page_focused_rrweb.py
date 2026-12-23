#!/usr/bin/env python3
"""Prepare a page-focused rrweb event file for rrvideo.

Resolves a target-page time window from HogQL analytics events (pathname +
timestamp), clips processed rrweb events to that window (with snapshot context
retained), and writes a clipped JSON file for rrvideo.

Multi-visit policy: first matching pageview entry through the last event whose
pathname matches the target pattern (one spanning window).

Callers must materialize HogQL event rows to ``--events-json`` (or pass
absolute epoch-ms ``--enter-ms`` / ``--exit-ms``) before invocation. Fetch-session
blobs and processed rrweb are not analytics pathname sources.

Page-window timestamps and processed rrweb timestamps must share the absolute
Unix epoch-ms domain. Domain mismatches fail explicitly (exit 1).

No matching target page yields status=skipped (exit 2). Never falls back to a
full-session clip.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

# rrweb event types: https://github.com/rrweb-io/rrweb
EVENT_META = 4
EVENT_FULL_SNAPSHOT = 2

DEFAULT_BUFFER_BEFORE_SEC = 60
DEFAULT_BUFFER_AFTER_SEC = 60
SKIP_EXIT_CODE = 2
# Absolute Unix epoch ms for ~2001-09-09. Values below this are treated as
# relative/session-offset timestamps, not wall-clock epoch milliseconds.
EPOCH_MS_FLOOR = 1_000_000_000_000


class TimestampDomainError(ValueError):
    """Page-window timestamps are not comparable to processed rrweb timestamps."""


def _pathname_from_url(url: str) -> str | None:
    try:
        path = urlparse(url).path
    except ValueError:
        return None
    return path if path else None


def _pathname_from_event(event: dict[str, Any]) -> str | None:
    props = event.get("properties")
    if isinstance(props, dict):
        pathname = props.get("$pathname")
        if isinstance(pathname, str) and pathname.strip():
            return pathname
        current_url = props.get("$current_url")
        if isinstance(current_url, str) and current_url.strip():
            return _pathname_from_url(current_url) or current_url
    pathname = event.get("pathname")
    if isinstance(pathname, str) and pathname.strip():
        return pathname
    current_url = event.get("current_url")
    if isinstance(current_url, str) and current_url.strip():
        return _pathname_from_url(current_url) or current_url
    return None


def _event_name(event: dict[str, Any]) -> str | None:
    name = event.get("event")
    if isinstance(name, str) and name.strip():
        return name
    return None


def _coerce_timestamp_ms(value: Any) -> int | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        ts = int(value)
        # HogQL / ISO-derived seconds → ms heuristic
        if ts < 10_000_000_000:
            ts *= 1000
        return ts
    if isinstance(value, str) and value.strip():
        text = value.strip()
        if text.isdigit():
            ts = int(text)
            if ts < 10_000_000_000:
                ts *= 1000
            return ts
        try:
            # HogQL DateTime is UTC. Treat naive strings as UTC.
            normalized = text.replace("Z", "+00:00")
            if " " in normalized and "T" not in normalized:
                normalized = normalized.replace(" ", "T", 1)
            dt = datetime.fromisoformat(normalized)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
            return int(dt.timestamp() * 1000)
        except ValueError:
            return None
    return None


def _event_timestamp_ms(event: dict[str, Any]) -> int | None:
    for key in ("timestamp", "timestamp_ms", "time"):
        ts = _coerce_timestamp_ms(event.get(key))
        if ts is not None:
            return ts
    return None


def _looks_like_epoch_ms(ts: int) -> bool:
    return ts >= EPOCH_MS_FLOOR


def normalize_session_events_payload(raw: Any) -> list[dict[str, Any]]:
    """Normalize HogQL/MCP event payloads into a list of event dicts.

    Accepts:
    - a JSON array of event objects
    - ``{"events": [...]}`` / ``{"results": [...dicts]}``
    - columnar HogQL ``{"columns": [...], "results": [[...], ...]}``
    """
    payload = raw
    if isinstance(payload, dict):
        if isinstance(payload.get("events"), list):
            payload = payload["events"]
        elif isinstance(payload.get("results"), list):
            columns = payload.get("columns")
            rows = payload["results"]
            if (
                isinstance(columns, list)
                and columns
                and all(isinstance(c, str) for c in columns)
                and rows
                and all(isinstance(r, list) for r in rows)
            ):
                payload = [dict(zip(columns, row)) for row in rows]
            else:
                payload = rows
        else:
            raise ValueError(
                "events JSON must be an array or an object with events[]/results[]"
            )

    if not isinstance(payload, list):
        raise ValueError("events JSON must contain a JSON array of events")

    return [e for e in payload if isinstance(e, dict)]


def assert_compatible_timestamp_domains(
    *,
    clip_start_ms: int,
    clip_end_ms: int,
    rrweb_events: list[Any],
) -> dict[str, Any]:
    """Reject clip windows that are not in the same time domain as rrweb.

    Processed PostHog rrweb events use absolute Unix epoch milliseconds.
    HogQL analytics timestamps must be converted to the same domain before
    clipping. Relative/session-offset windows against absolute rrweb (or the
    reverse) are rejected instead of silently producing an empty clip.
    """
    rrweb_ts = [
        ts
        for ts in (_rrweb_timestamp_ms(event) for event in rrweb_events)
        if ts is not None
    ]
    if not rrweb_ts:
        raise TimestampDomainError(
            "timestamp_domain_mismatch: processed rrweb has no numeric timestamps"
        )

    rr_min = min(rrweb_ts)
    rr_max = max(rrweb_ts)
    window_is_epoch = _looks_like_epoch_ms(clip_start_ms) or _looks_like_epoch_ms(
        clip_end_ms
    )
    rrweb_is_epoch = _looks_like_epoch_ms(rr_min) or _looks_like_epoch_ms(rr_max)

    if window_is_epoch != rrweb_is_epoch:
        raise TimestampDomainError(
            "timestamp_domain_mismatch: page window is "
            f"{'epoch_ms' if window_is_epoch else 'relative_or_unknown'} but rrweb is "
            f"{'epoch_ms' if rrweb_is_epoch else 'relative_or_unknown'} "
            f"(window=[{clip_start_ms}, {clip_end_ms}], rrweb=[{rr_min}, {rr_max}])"
        )

    if clip_end_ms < rr_min or clip_start_ms > rr_max:
        raise TimestampDomainError(
            "timestamp_domain_mismatch: clip window does not overlap rrweb range "
            f"(window=[{clip_start_ms}, {clip_end_ms}], rrweb=[{rr_min}, {rr_max}])"
        )

    return {
        "rrweb_min_ms": rr_min,
        "rrweb_max_ms": rr_max,
        "domain": "epoch_ms" if rrweb_is_epoch else "relative_or_unknown",
    }


def _compile_target_page(pattern: str) -> re.Pattern[str]:
    return re.compile(pattern)


def resolve_page_window(
    events: list[dict[str, Any]],
    target_page: str,
    *,
    buffer_before_sec: int = DEFAULT_BUFFER_BEFORE_SEC,
    buffer_after_sec: int = DEFAULT_BUFFER_AFTER_SEC,
) -> dict[str, Any] | None:
    """Return clip window metadata, or None when the target page never matches.

    Multi-visit: first matching $pageview (else first matching event) through
    the last matching event on the pattern.
    """
    regex = _compile_target_page(target_page)
    matching: list[tuple[int, dict[str, Any]]] = []
    for event in events:
        if not isinstance(event, dict):
            continue
        pathname = _pathname_from_event(event)
        if pathname is None or regex.search(pathname) is None:
            continue
        ts = _event_timestamp_ms(event)
        if ts is None:
            continue
        matching.append((ts, event))

    if not matching:
        return None

    matching.sort(key=lambda item: item[0])
    pageviews = [
        (ts, ev) for ts, ev in matching if _event_name(ev) in {"$pageview", "pageview"}
    ]
    if pageviews:
        enter_ms = pageviews[0][0]
        enter_source = "first_pageview"
    else:
        enter_ms = matching[0][0]
        enter_source = "first_matching_event"

    exit_ms = matching[-1][0]
    if exit_ms < enter_ms:
        exit_ms = enter_ms

    start_ms = max(0, enter_ms - buffer_before_sec * 1000)
    end_ms = exit_ms + buffer_after_sec * 1000

    return {
        "matched": True,
        "target_page": target_page,
        "page_enter_ms": enter_ms,
        "page_exit_ms": exit_ms,
        "clip_start_ms": start_ms,
        "clip_end_ms": end_ms,
        "buffer_before_sec": buffer_before_sec,
        "buffer_after_sec": buffer_after_sec,
        "match_count": len(matching),
        "multi_visit_policy": "first_entry_through_last_matching_event",
        "enter_source": enter_source,
    }


def _load_json(path: Path) -> Any:
    return json.loads(path.read_text(encoding="utf-8"))


def _extract_rrweb_events(payload: Any) -> tuple[list[Any], dict[str, Any] | None]:
    """Return (events_list, wrapper_dict_or_None)."""
    if isinstance(payload, list):
        return payload, None
    if isinstance(payload, dict):
        events = payload.get("events")
        if isinstance(events, list):
            return events, payload
    raise ValueError("Processed rrweb JSON must be a list or an object with events[]")


def _rrweb_timestamp_ms(event: Any) -> int | None:
    if not isinstance(event, dict):
        return None
    value = event.get("timestamp")
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return int(value)
    return None


def _is_full_snapshot(event: Any) -> bool:
    return isinstance(event, dict) and event.get("type") == EVENT_FULL_SNAPSHOT


def _is_meta(event: Any) -> bool:
    return isinstance(event, dict) and event.get("type") == EVENT_META


def clip_rrweb_events(
    events: list[Any],
    *,
    clip_start_ms: int,
    clip_end_ms: int,
) -> list[Any]:
    """Clip rrweb events to [clip_start_ms, clip_end_ms], keeping snapshot context.

    Retains the latest FullSnapshot at or before clip_start_ms (and the Meta
    event immediately preceding it, when present) so rrvideo can initialize
    replay even when the window starts mid-session.
    """
    if clip_end_ms < clip_start_ms:
        raise ValueError(
            f"clip_end_ms ({clip_end_ms}) must be >= clip_start_ms ({clip_start_ms})"
        )

    snapshot_idx: int | None = None
    for idx, event in enumerate(events):
        ts = _rrweb_timestamp_ms(event)
        if ts is None:
            continue
        if ts > clip_start_ms:
            break
        if _is_full_snapshot(event):
            snapshot_idx = idx

    context: list[Any] = []
    if snapshot_idx is not None:
        if snapshot_idx > 0 and _is_meta(events[snapshot_idx - 1]):
            meta_ts = _rrweb_timestamp_ms(events[snapshot_idx - 1])
            snap_ts = _rrweb_timestamp_ms(events[snapshot_idx])
            # Keep meta when it is tightly bound to the snapshot.
            if (
                meta_ts is not None
                and snap_ts is not None
                and snap_ts - meta_ts <= 5000
            ):
                context.append(events[snapshot_idx - 1])
        context.append(events[snapshot_idx])

    window_events: list[Any] = []
    for event in events:
        ts = _rrweb_timestamp_ms(event)
        if ts is None:
            continue
        if clip_start_ms <= ts <= clip_end_ms:
            window_events.append(event)

    if not context:
        return window_events

    # Avoid duplicating snapshot/meta already inside the window.
    context_ids = {id(ev) for ev in context}
    filtered_window = [ev for ev in window_events if id(ev) not in context_ids]
    return context + filtered_window


def prepare_page_focused_rrweb(
    *,
    processed_payload: Any,
    target_page: str | None = None,
    session_events: list[dict[str, Any]] | None = None,
    enter_ms: int | None = None,
    exit_ms: int | None = None,
    buffer_before_sec: int = DEFAULT_BUFFER_BEFORE_SEC,
    buffer_after_sec: int = DEFAULT_BUFFER_AFTER_SEC,
) -> dict[str, Any]:
    """Compute window + clipped events, or return skipped status."""
    window: dict[str, Any] | None
    if enter_ms is not None and exit_ms is not None:
        start_ms = max(0, enter_ms - buffer_before_sec * 1000)
        end_ms = exit_ms + buffer_after_sec * 1000
        window = {
            "matched": True,
            "target_page": target_page,
            "page_enter_ms": enter_ms,
            "page_exit_ms": exit_ms,
            "clip_start_ms": start_ms,
            "clip_end_ms": end_ms,
            "buffer_before_sec": buffer_before_sec,
            "buffer_after_sec": buffer_after_sec,
            "multi_visit_policy": "first_entry_through_last_matching_event",
            "enter_source": "explicit_timestamps",
        }
    elif session_events is not None and target_page:
        window = resolve_page_window(
            session_events,
            target_page,
            buffer_before_sec=buffer_before_sec,
            buffer_after_sec=buffer_after_sec,
        )
    else:
        raise ValueError(
            "Provide either (--enter-ms and --exit-ms) or "
            "(--events-json and --target-page)"
        )

    if window is None:
        return {
            "status": "skipped",
            "reason": "no_matching_target_page",
            "target_page": target_page,
            "multi_visit_policy": "first_entry_through_last_matching_event",
        }

    events, wrapper = _extract_rrweb_events(processed_payload)
    domain = assert_compatible_timestamp_domains(
        clip_start_ms=int(window["clip_start_ms"]),
        clip_end_ms=int(window["clip_end_ms"]),
        rrweb_events=events,
    )
    clipped = clip_rrweb_events(
        events,
        clip_start_ms=int(window["clip_start_ms"]),
        clip_end_ms=int(window["clip_end_ms"]),
    )
    if not clipped:
        raise TimestampDomainError(
            "empty_clip_after_domain_check: clip window produced zero rrweb events "
            f"(window=[{window['clip_start_ms']}, {window['clip_end_ms']}], "
            f"rrweb=[{domain['rrweb_min_ms']}, {domain['rrweb_max_ms']}])"
        )

    if wrapper is None:
        clipped_payload: Any = clipped
    else:
        clipped_payload = dict(wrapper)
        clipped_payload["events"] = clipped

    return {
        "status": "ready",
        "window": window,
        "timestamp_domain": domain,
        "event_count_before": len(events),
        "event_count_after": len(clipped),
        "clipped_payload": clipped_payload,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--processed-json",
        required=True,
        help="Path to posthog_process_session rrweb JSON",
    )
    parser.add_argument(
        "--output",
        required=True,
        help="Path to write clipped rrweb JSON for rrvideo",
    )
    parser.add_argument(
        "--target-page",
        help="Regex or path pattern (e.g. /welcome/r/.*)",
    )
    parser.add_argument(
        "--events-json",
        help=(
            "Required unless --enter-ms/--exit-ms are both set. JSON file of "
            "HogQL analytics events (pathname + timestamp) used to resolve page "
            "timing. Must exist on disk before invocation."
        ),
    )
    parser.add_argument(
        "--enter-ms",
        type=int,
        help="Explicit page-enter timestamp in absolute epoch milliseconds",
    )
    parser.add_argument(
        "--exit-ms",
        type=int,
        help="Explicit page-exit timestamp in absolute epoch milliseconds",
    )
    parser.add_argument(
        "--buffer-before-sec",
        type=int,
        default=DEFAULT_BUFFER_BEFORE_SEC,
        help="Seconds retained before page enter (default 60)",
    )
    parser.add_argument(
        "--buffer-after-sec",
        type=int,
        default=DEFAULT_BUFFER_AFTER_SEC,
        help="Seconds retained after page exit (default 60)",
    )
    parser.add_argument(
        "--metadata-json",
        help="Optional path to write preparation metadata JSON",
    )
    args = parser.parse_args(argv)

    try:
        processed_path = Path(args.processed_json)
        if not processed_path.is_file():
            raise FileNotFoundError(f"Missing processed rrweb file: {processed_path}")
        processed_payload = _load_json(processed_path)

        session_events: list[dict[str, Any]] | None = None
        if args.events_json:
            events_path = Path(args.events_json)
            if not events_path.is_file():
                raise FileNotFoundError(
                    "Missing events JSON (materialize HogQL analytics events first): "
                    f"{events_path}"
                )
            session_events = normalize_session_events_payload(_load_json(events_path))
        elif args.enter_ms is None or args.exit_ms is None:
            raise ValueError(
                "Provide --events-json (preferred: HogQL materialization) or both "
                "--enter-ms and --exit-ms as absolute epoch milliseconds"
            )

        result = prepare_page_focused_rrweb(
            processed_payload=processed_payload,
            target_page=args.target_page,
            session_events=session_events,
            enter_ms=args.enter_ms,
            exit_ms=args.exit_ms,
            buffer_before_sec=args.buffer_before_sec,
            buffer_after_sec=args.buffer_after_sec,
        )

        meta = {k: v for k, v in result.items() if k != "clipped_payload"}
        if args.metadata_json:
            Path(args.metadata_json).write_text(
                json.dumps(meta, indent=2, sort_keys=True) + "\n",
                encoding="utf-8",
            )

        if result["status"] == "skipped":
            print(json.dumps(meta, indent=2, sort_keys=True))
            return SKIP_EXIT_CODE

        output_path = Path(args.output)
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_text(
            json.dumps(result["clipped_payload"], separators=(",", ":")),
            encoding="utf-8",
        )
        print(json.dumps(meta, indent=2, sort_keys=True))
        return 0
    except Exception as exc:  # noqa: BLE001 - CLI boundary
        print(
            json.dumps(
                {
                    "status": "error",
                    "type": (
                        "timestamp_domain_mismatch"
                        if isinstance(exc, TimestampDomainError)
                        else "prepare_page_focused_failed"
                    ),
                    "message": str(exc),
                }
            ),
            file=sys.stderr,
        )
        return 1


if __name__ == "__main__":
    sys.exit(main())
