#!/usr/bin/env python3
"""
truncate-text.py — Truncate large text blobs for LLM analysis.

This utility keeps the beginning and end of an input stream, inserting a marker
in the middle when the input exceeds a size threshold. This is useful for
diffs or logs that are too large to include in a prompt.

Usage:
  cat big.txt | python3 truncate-text.py --max-bytes 50000
  python3 truncate-text.py --input big.txt --output small.txt --max-bytes 50000
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

_MARKER_TEMPLATE = (
    "\n\n"
    "… [TRUNCATED {truncated_bytes} bytes; kept first {head_bytes} and last {tail_bytes}] …\n"
    "\n"
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Truncate large text blobs")
    parser.add_argument(
        "--max-bytes",
        type=int,
        required=True,
        help="Maximum number of bytes to output (UTF-8).",
    )
    parser.add_argument(
        "--input",
        type=str,
        default=None,
        help="Optional input file path. If omitted, reads from stdin.",
    )
    parser.add_argument(
        "--output",
        type=str,
        default=None,
        help="Optional output file path. If omitted, writes to stdout.",
    )
    parser.add_argument(
        "--head-ratio",
        type=float,
        default=0.6,
        help="Fraction of max-bytes allocated to the head portion (0-1).",
    )
    return parser.parse_args()


def _read_all_bytes(path: str | None) -> bytes:
    if path is None:
        return sys.stdin.buffer.read()
    return Path(path).read_bytes()


def _write_all_bytes(path: str | None, data: bytes) -> None:
    if path is None:
        sys.stdout.buffer.write(data)
        return
    Path(path).write_bytes(data)


def truncate_bytes(data: bytes, max_bytes: int, head_ratio: float) -> bytes:
    if max_bytes <= 0:
        raise ValueError("--max-bytes must be > 0")
    if not (0.0 < head_ratio < 1.0):
        raise ValueError("--head-ratio must be between 0 and 1 (exclusive)")

    if len(data) <= max_bytes:
        return data

    head_bytes = int(max_bytes * head_ratio)
    tail_bytes = max_bytes - head_bytes

    # Ensure marker fits; if not, fall back to hard cut.
    marker = _MARKER_TEMPLATE.format(
        truncated_bytes=max(0, len(data) - (head_bytes + tail_bytes)),
        head_bytes=head_bytes,
        tail_bytes=tail_bytes,
    ).encode("utf-8", errors="replace")

    # Make sure we don't exceed max_bytes after inserting marker.
    if len(marker) >= max_bytes:
        return data[:max_bytes]

    remaining = max_bytes - len(marker)
    head_bytes = int(remaining * head_ratio)
    tail_bytes = remaining - head_bytes

    head = data[:head_bytes]
    tail = data[-tail_bytes:] if tail_bytes > 0 else b""
    truncated_bytes = max(0, len(data) - (head_bytes + tail_bytes))
    marker = _MARKER_TEMPLATE.format(
        truncated_bytes=truncated_bytes,
        head_bytes=head_bytes,
        tail_bytes=tail_bytes,
    ).encode("utf-8", errors="replace")
    return head + marker + tail


def main() -> None:
    args = parse_args()
    try:
        raw = _read_all_bytes(args.input)
        out = truncate_bytes(raw, max_bytes=args.max_bytes, head_ratio=args.head_ratio)
        _write_all_bytes(args.output, out)
    except Exception as e:
        print(f"Error: {e}", file=sys.stderr)
        raise SystemExit(1) from e


if __name__ == "__main__":
    main()
