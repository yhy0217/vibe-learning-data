#!/usr/bin/env python3
"""Shared best-effort DogStatsD Unix socket emitter for e2e ops scripts."""

from __future__ import annotations

import os
import socket
from collections.abc import Iterable, Mapping
from typing import Union

DogStatsdTags = Union[Mapping[str, object], Iterable[tuple[str, object]]]


def normalize_dogstatsd_socket(raw: str | None) -> str | None:
    """Return the bare filesystem path for a DogStatsD UDS env value."""
    if raw is None:
        return None
    normalized = raw.strip().removeprefix("unix://")
    return normalized or None


def _format_tags(tags: DogStatsdTags) -> list[str]:
    items = tags.items() if isinstance(tags, Mapping) else tags
    return [f"{key}:{value}" for key, value in items if value]


def emit_dogstatsd_metric(
    metric: str,
    value: int,
    metric_type: str,
    tags: DogStatsdTags = (),
    *,
    require_existing_socket: bool = False,
    socket_env: str = "DD_DOGSTATSD_SOCKET",
) -> str | None:
    """Emit a DogStatsD packet, returning a non-fatal error string on failure."""
    socket_path = normalize_dogstatsd_socket(os.environ.get(socket_env))
    if socket_path is None:
        return None
    if require_existing_socket and not os.path.exists(socket_path):
        return f"dogstatsd socket not found: {socket_path}"

    packet = f"{metric}:{value}|{metric_type}"
    tag_values = _format_tags(tags)
    if tag_values:
        packet += "|#" + ",".join(tag_values)

    try:
        with socket.socket(socket.AF_UNIX, socket.SOCK_DGRAM) as sock:
            sock.connect(socket_path)
            sock.send(packet.encode("utf-8"))
    except OSError as exc:
        return f"{type(exc).__name__}: {exc}"
    return None
