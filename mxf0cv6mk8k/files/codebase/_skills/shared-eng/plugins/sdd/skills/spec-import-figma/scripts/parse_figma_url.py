#!/usr/bin/env python3
"""
parse_figma_url.py — Parse a Figma URL to extract file key and node ID

Usage:
    python3 parse_figma_url.py <figma-url>

Output (stdout):
    {
      "file_key": "hdcvpXRiAEVbVZPmEx7em8",
      "node_id": "2002:6",
      "mode": "dev",
      "valid": true
    }

Exit codes:
    0 — success
    1 — error (no URL provided, invalid URL format)
"""

import json
import re
import sys

# ---------------------------------------------------------------------------
# Core parse function
# ---------------------------------------------------------------------------


def parse_figma_url(url: str) -> dict:
    """Parse a Figma URL and return a dict with file_key, node_id, mode, valid.

    Raises ValueError on invalid or missing URL.
    """
    if not url:
        raise ValueError("No URL provided")

    # Extract file key from /design/{key} or /file/{key}
    file_key_match = re.search(r"figma\.com/(design|file)/([a-zA-Z0-9]+)", url)
    if not file_key_match:
        raise ValueError(
            "Invalid Figma URL format\n\n"
            "Expected format:\n"
            "  https://www.figma.com/design/{fileKey}/?node-id={nodeId}\n"
            "  https://www.figma.com/file/{fileKey}/\n\n"
            "Example:\n"
            "  https://www.figma.com/design/hdcvpXRiAEVbVZPmEx7em8/?node-id=2002-6"
        )

    file_key = file_key_match.group(2)

    # Extract optional node-id param and convert hyphen to colon (2002-6 -> 2002:6)
    node_id = ""
    node_id_match = re.search(r"node-id=([0-9:-]+)", url)
    if node_id_match:
        node_id = node_id_match.group(1).replace("-", ":")

    # Extract optional mode param (?m= or &m=)
    mode = ""
    mode_match = re.search(r"[?&]m=(dev|design|prototype)", url)
    if mode_match:
        mode = mode_match.group(1)

    return {
        "file_key": file_key,
        "node_id": node_id,
        "mode": mode,
        "valid": True,
    }


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------


def main():
    if len(sys.argv) != 2:
        print("Error: No URL provided", file=sys.stderr)
        print(f"Usage: {sys.argv[0]} <figma-url>", file=sys.stderr)
        sys.exit(1)

    url = sys.argv[1]

    try:
        result = parse_figma_url(url)
    except ValueError as e:
        print(f"Error: {e}", file=sys.stderr)
        sys.exit(1)

    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
